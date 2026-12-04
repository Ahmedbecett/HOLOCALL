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
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.holocall.design.theme.HolocallTheme
import com.holocall.messages.R
import com.holocall.network.BuildConfig

private data class ChatPalette(
    val background: Color,
    val surface: Color,
    val composer: Color,
    val divider: Color,
    val incomingBubble: Color,
    val outgoingBubble: Color,
    val primaryText: Color,
    val secondaryText: Color,
    val outgoingText: Color,
    val accent: Color,
    val error: Color,
    val success: Color,
    val mediaPlaceholder: Color,
    val quotedReply: Color,
) {
    companion object {
        val Dark = ChatPalette(
            background = Color(0xFF0D1218),
            surface = Color(0xFF151C24),
            composer = Color(0xFF171F29),
            divider = Color(0xFF2A3440),
            incomingBubble = Color(0xFF202A35),
            outgoingBubble = Color(0xFF28528B),
            primaryText = Color(0xFFF4F6F8),
            secondaryText = Color(0xFFA8B3C0),
            outgoingText = Color(0xFFFFFFFF),
            accent = Color(0xFF82AAFF),
            error = Color(0xFFFF7A83),
            success = Color(0xFF4AD39A),
            mediaPlaceholder = Color(0xFF202A35),
            quotedReply = Color(0xFF151C24),
        )
        val Light = ChatPalette(
            background = Color(0xFFF5F6F8),
            surface = Color(0xFFFFFFFF),
            composer = Color(0xFFFFFFFF),
            divider = Color(0xFFDDE2E8),
            incomingBubble = Color(0xFFFFFFFF),
            outgoingBubble = Color(0xFFDCEAFF),
            primaryText = Color(0xFF171B22),
            secondaryText = Color(0xFF667085),
            outgoingText = Color(0xFF18385F),
            accent = Color(0xFF2867D9),
            error = Color(0xFFC43B48),
            success = Color(0xFF18794E),
            mediaPlaceholder = Color(0xFFE7EBF1),
            quotedReply = Color(0xFFF0F3F7),
        )
    }
}

/**
 * Chat detail screen — text, voice notes, images, videos, files, and location
 * sharing in a clean layout that follows the device light/dark appearance.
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
    val context = LocalContext.current
    val layoutDirection = if (
        context.resources.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
    ) LayoutDirection.Rtl else LayoutDirection.Ltr

    // The chat deliberately does NOT install its own theme any more: it used
    // to force the system palette while the rest of the app stayed dark, which
    // is exactly the "white chat inside a black app" bug. It now inherits the
    // single app theme (System / Light / Dark).
    CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
        ChatScreenContent(
            conversationId = conversationId,
            peerId = peerId,
            peerName = peerName,
            onBack = onBack,
            onStartCall = onStartCall,
            onOpenPeerProfile = onOpenPeerProfile,
            viewModel = viewModel,
            inCall = inCall,
        )
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreenContent(
    conversationId: String,
    peerId: String,
    peerName: String,
    onBack: () -> Unit,
    onStartCall: (peerId: String, callMode: String) -> Unit,
    onOpenPeerProfile: (peerId: String) -> Unit,
    viewModel: ChatViewModel?,
    inCall: Boolean,
) {
    val vm = viewModel ?: return
    val state by vm.state.collectAsState()
    val authHeader by vm.authHeader.collectAsState()
    val callAudioActive = inCall || state.callActive
    val context = LocalContext.current
    val palette = if (com.holocall.design.theme.HolocallColors.isDark) ChatPalette.Dark else ChatPalette.Light
    var imageViewerMessage by remember { mutableStateOf<ChatMessage?>(null) }
    var videoViewerFile by remember { mutableStateOf<java.io.File?>(null) }
    var videoViewerTitle by remember { mutableStateOf("Video") }
    val displayPeerName = state.peerNickname?.takeIf { it.isNotBlank() }
        ?: state.conversationTitle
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
    var showNicknameDialog by remember { mutableStateOf(false) }
    var nicknameDraft by remember { mutableStateOf("") }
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
                                    modifier = Modifier.size(38.dp)
                                        .clip(com.holocall.design.theme.avatarShape()),
                                )
                            } else {
                                Surface(
                                    shape = com.holocall.design.theme.avatarShape(),
                                    color = palette.accent.copy(alpha = 0.25f),
                                ) {
                                    Box(Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                        Text(
                                            displayPeerName.take(1).uppercase(),
                                            fontSize = 16.sp,
                                            color = palette.accent,
                                        )
                                    }
                                }
                            }
                            if (state.peerOnline) {
                                Surface(
                                    shape = androidx.compose.foundation.shape.CircleShape,
                                    color = palette.success,
                                    modifier = Modifier.align(Alignment.BottomEnd).size(11.dp),
                                ) {}
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                displayPeerName,
                                style = MaterialTheme.typography.titleMedium,
                                color = palette.primaryText,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                            Text(
                                if (state.peerTyping) "typing…" else if (state.peerOnline) "Online" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (state.peerTyping) palette.accent else palette.success,
                                maxLines = 1,
                            )
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = palette.primaryText)
                    }
                },
                actions = {
                    if (!state.isGroup && !callAudioActive) {
                        IconButton(onClick = { onStartCall(vm.peerId, "AUDIO") }) {
                            Icon(Icons.Default.Call, "Voice call", tint = palette.accent)
                        }
                        IconButton(onClick = { onStartCall(vm.peerId, "VIDEO") }) {
                            Icon(Icons.Default.Videocam, "Video call", tint = palette.accent)
                        }
                        IconButton(onClick = { onStartCall(vm.peerId, "HOLOGRAM") }) {
                            Icon(Icons.Default.ViewInAr, "3D human call", tint = palette.accent)
                        }
        }
                    Box {
                        IconButton(onClick = { moreActionsOpen = true }) {
                            Icon(Icons.Default.MoreVert, "More", tint = palette.secondaryText)
                        }
                        DropdownMenu(
                            expanded = moreActionsOpen,
                            onDismissRequest = { moreActionsOpen = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text(if (searchOpen) "Close search" else "Search in chat", color = palette.primaryText) },
                                onClick = {
                                    moreActionsOpen = false
                                    searchOpen = !searchOpen
                                    if (!searchOpen) searchQuery = ""
                                },
                                leadingIcon = { Icon(Icons.Default.Search, null, tint = palette.accent) },
                            )
                            DropdownMenuItem(
                                text = { Text("Chat theme", color = palette.primaryText) },
                                onClick = { moreActionsOpen = false; showThemeDialog = true },
                                leadingIcon = { Icon(Icons.Default.Palette, null, tint = palette.accent) },
                            )
                            if (!state.isGroup) {
                                DropdownMenuItem(
                                    text = { Text("Nickname", color = palette.primaryText) },
                                    onClick = {
                                        moreActionsOpen = false
                                        nicknameDraft = state.peerNickname.orEmpty()
                                        showNicknameDialog = true
                                    },
                                    leadingIcon = { Icon(Icons.Default.Edit, null, tint = palette.accent) },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("AI summary", color = palette.primaryText) },
                                onClick = { moreActionsOpen = false; vm.summarize() },
                                leadingIcon = { Icon(Icons.Default.AutoAwesome, null, tint = palette.accent) },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = palette.background,
                    titleContentColor = palette.primaryText,
                    navigationIconContentColor = palette.primaryText,
                    actionIconContentColor = palette.secondaryText,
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
                    Modifier.fillMaxSize().background(palette.background.copy(alpha = 0.72f)),
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(palette.background),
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
                    placeholder = { Text("Search in this chat…", color = palette.secondaryText) },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = palette.primaryText),
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.accent,
                        unfocusedBorderColor = palette.divider,
                        focusedTextColor = palette.primaryText,
                        unfocusedTextColor = palette.primaryText,
                        cursorColor = palette.accent,
                    ),
                )
            }
            // Typing indicator (WebSocket bridge — real peer activity).
            if (state.peerTyping) {
                Text(
                    "typing…",
                    color = palette.accent,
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
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (state.loading && state.messages.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(color = palette.accent)
                        }
                    }
                }
                items(state.messages, key = { it.id }) { msg ->
                    MessageBubble(
                        message = msg,
                        palette = palette,
                        playing = state.playingMessageId == msg.id,
                        onPlayPause = { vm.togglePlayback(msg) },
                        imageAuthHeader = authHeader,
                        onDownloadAttachment = { target, callback -> vm.downloadAttachment(target, callback) },
                        onOpenPhoto = { imageViewerMessage = it },
                        onOpenVideo = { file, target ->
                            videoViewerFile?.takeIf { it != file }?.delete()
                            videoViewerFile = file
                            videoViewerTitle = target.mediaFileName ?: "Video"
                        },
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
                    color = palette.error,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    textAlign = TextAlign.Center,
                )
            }

            // Stage A: scheduled-notice banner
            state.scheduledNotice?.let { notice ->
                Text(
                    text = notice,
                    color = palette.success,
                    fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
            }

            if (callAudioActive) {
                Text(
                    "Voice-note recording is unavailable during a call to protect call audio.",
                    color = palette.secondaryText,
                    fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 3.dp),
                    textAlign = TextAlign.Center,
                )
            }

            if (state.recording || state.voicePreviewAvailable) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(18.dp),
                    color = palette.surface,
                    border = androidx.compose.foundation.BorderStroke(
                        1.dp,
                        palette.accent.copy(alpha = 0.35f),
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
                            Icon(Icons.Default.DeleteOutline, "Discard voice message", tint = palette.error)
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
                                color = palette.primaryText,
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            AudioWaveform(
                                levels = state.voiceLevels,
                                modifier = Modifier.fillMaxWidth().height(28.dp),
                                color = if (state.recording) palette.error else palette.accent,
                            )
                        }
                        if (state.recording) {
                            IconButton(
                                onClick = { if (state.recordingPaused) vm.resumeRecording() else vm.pauseRecording() },
                            ) {
                                Icon(
                                    if (state.recordingPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                                    if (state.recordingPaused) "Resume recording" else "Pause recording",
                                    tint = palette.accent,
                                )
                            }
                            IconButton(onClick = { vm.finishRecording() }) {
                                Icon(Icons.Default.StopCircle, "Stop and preview", tint = palette.success)
                            }
                        } else {
                            IconButton(onClick = { vm.toggleVoicePreviewPlayback() }, enabled = !state.uploadingVoice) {
                                Icon(
                                    if (state.voicePreviewPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    if (state.voicePreviewPlaying) "Pause preview" else "Play preview",
                                    tint = palette.accent,
                                )
                            }
                            IconButton(onClick = { vm.sendVoicePreview() }, enabled = !state.uploadingVoice) {
                                Icon(Icons.AutoMirrored.Filled.Send, "Send voice message", tint = palette.success)
                            }
                        }
                    }
                }
            }

            // Keep the reply context and upload state above the input, with the composer pinned last.
            state.replyTo?.let { reply ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = palette.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Reply, contentDescription = null, tint = palette.accent)
                        Column(Modifier.weight(1f).padding(8.dp)) {
                            Text(
                                reply.senderName?.takeIf { it.isNotBlank() } ?: "Reply",
                                color = palette.accent,
                                style = MaterialTheme.typography.labelMedium,
                            )
                            Text(
                                reply.text ?: when (reply.type) {
                                    "AUDIO" -> "🎤 Voice message"
                                    "IMAGE" -> "📷 Photo"
                                    "LOCATION" -> "📍 Location"
                                    else -> "Message"
                                },
                                color = palette.secondaryText,
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { vm.setReplyTo(null) }) {
                            Icon(Icons.Default.Close, "Cancel reply", tint = palette.secondaryText)
                        }
                    }
                }
            }

            if (state.uploadingVoice) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                    color = palette.accent,
                )
            }

            // Compact, flat composer with a rounded input surface.
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                shape = RoundedCornerShape(26.dp),
                color = palette.composer,
                border = androidx.compose.foundation.BorderStroke(1.dp, palette.divider),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = input,
                        onValueChange = {
                            input = it
                            vm.notifyTyping()
                        },
                        modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                        placeholder = {
                            Text(
                                "Message…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.secondaryText,
                            )
                        },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.primaryText),
                        minLines = 1,
                        maxLines = 4,
                        shape = RoundedCornerShape(24.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color.Transparent,
                            unfocusedBorderColor = Color.Transparent,
                            focusedTextColor = palette.primaryText,
                            unfocusedTextColor = palette.primaryText,
                            cursorColor = palette.accent,
                        ),
                    )

                    var attachmentMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { attachmentMenu = true }, enabled = !state.sending) {
                            Icon(Icons.Default.AttachFile, "Attachments", tint = palette.accent)
                        }
                        DropdownMenu(
                            expanded = attachmentMenu,
                            onDismissRequest = { attachmentMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Take photo", color = palette.primaryText) },
                                leadingIcon = { Icon(Icons.Default.CameraAlt, null, tint = palette.accent) },
                                onClick = {
                                    attachmentMenu = false
                                    runCatching {
                                        val directory = java.io.File(context.cacheDir, "chat_media")
                                        if (!directory.exists() && !directory.mkdirs()) {
                                            error("Couldn't prepare camera storage")
                                        }
                                        val photoFile = java.io.File(
                                            directory,
                                            "capture_${System.currentTimeMillis()}.jpg",
                                        )
                                        val captureUri = androidx.core.content.FileProvider.getUriForFile(
                                            context,
                                            "${context.packageName}.fileprovider",
                                            photoFile,
                                        )
                                        cameraCaptureFile = photoFile
                                        cameraCaptureUri = captureUri
                                        cameraCapture.launch(captureUri)
                                    }.onFailure {
                                        cameraCaptureFile?.delete()
                                        cameraCaptureFile = null
                                        cameraCaptureUri = null
                                        android.widget.Toast.makeText(
                                            context,
                                            "Couldn't open the camera",
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Choose photo", color = palette.primaryText) },
                                leadingIcon = { Icon(Icons.Default.Image, null, tint = palette.accent) },
                                onClick = {
                                    attachmentMenu = false
                                    imagePicker.launch("image/*")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Choose video", color = palette.primaryText) },
                                leadingIcon = { Icon(Icons.Default.VideoLibrary, null, tint = palette.accent) },
                                onClick = {
                                    attachmentMenu = false
                                    videoPicker.launch("video/*")
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Choose file (up to 3.5 MB)", color = palette.primaryText) },
                                leadingIcon = { Icon(Icons.Default.AttachFile, null, tint = palette.accent) },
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
                                text = { Text("Share location", color = palette.primaryText) },
                                leadingIcon = { Icon(Icons.Default.LocationOn, null, tint = palette.accent) },
                                onClick = {
                                    attachmentMenu = false
                                    if (vm.state.value.hasLocationPermission) {
                                        vm.sendLocation()
                                    } else {
                                        locationPermissionLauncher.launch(
                                            arrayOf(
                                                Manifest.permission.ACCESS_FINE_LOCATION,
                                                Manifest.permission.ACCESS_COARSE_LOCATION,
                                            ),
                                        )
                                    }
                                },
                            )
                            if (input.isNotBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Rewrite with AI", color = palette.primaryText) },
                                    leadingIcon = { Icon(Icons.Default.AutoFixHigh, null, tint = palette.accent) },
                                    onClick = {
                                        attachmentMenu = false
                                        vm.rephraseDraft(input, "friendly")
                                    },
                                )
                            }
                        }
                    }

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
                            tint = if (recordingNow) palette.error else palette.accent,
                        )
                    }

                    val canSend = input.isNotBlank() && !state.sending
                    var sendMenu by remember { mutableStateOf(false) }
                    Box {
                        Box(
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .background(if (canSend) palette.accent else palette.divider)
                                .combinedClickable(
                                    enabled = canSend,
                                    onClick = {
                                        vm.sendText(input)
                                        input = ""
                                    },
                                    onLongClick = { sendMenu = true },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Send,
                                contentDescription = "Send message",
                                tint = if (canSend) palette.outgoingText else palette.secondaryText,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = sendMenu,
                            onDismissRequest = { sendMenu = false },
                        ) {
                            Text(
                                "Schedule for:",
                                color = palette.secondaryText,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(8.dp),
                            )
                            listOf(
                                15 to "15 minutes",
                                60 to "1 hour",
                                180 to "3 hours",
                                540 to "Tomorrow 9:00",
                            ).forEach { (minutes, label) ->
                                DropdownMenuItem(
                                    text = { Text(label, color = palette.primaryText) },
                                    onClick = {
                                        sendMenu = false
                                        vm.sendScheduled(input, minutes)
                                        input = ""
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Stage B: STT/summary result dialog
            state.voiceToolResult?.let { vt ->
                AlertDialog(
                    onDismissRequest = { vm.dismissVoiceTool() },
                    containerColor = palette.surface,
                    titleContentColor = palette.primaryText,
                    textContentColor = palette.primaryText,
                    confirmButton = { TextButton(onClick = { vm.dismissVoiceTool() }) { Text("Close") } },
                    title = { Text(if (vt.summary != null) "Voice summary" else "Transcript") },
                    text = {
                        Column {
                            if (!vt.ok) {
                                Text(vt.reason ?: "AI unavailable", color = palette.error)
                            } else {
                                vt.summary?.let { Text(it, style = MaterialTheme.typography.bodyLarge) }
                                vt.transcript?.let {
                                    Spacer(Modifier.height(8.dp))
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = palette.secondaryText)
                                }
                                if (vt.transcript == null && vt.summary == null) Text("No speech detected")
                            }
                        }
                    },
                )
            }

        }
    }
    }
    imageViewerMessage?.let { message ->
        PhotoViewerDialog(
            message = message,
            authHeader = authHeader,
            palette = palette,
            onDismiss = { imageViewerMessage = null },
        )
    }
    videoViewerFile?.let { file ->
        VideoViewerDialog(
            file = file,
            title = videoViewerTitle,
            onDismiss = {
                videoViewerFile = null
                file.delete()
            },
        )
    }
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            containerColor = palette.surface,
            titleContentColor = palette.primaryText,
            textContentColor = palette.secondaryText,
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) {
                    Text("Done", color = palette.accent)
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
                                colors = RadioButtonDefaults.colors(selectedColor = palette.accent),
                            )
                            Column(Modifier.weight(1f)) {
                                Text(details.first, color = palette.primaryText)
                                Text(details.second, fontSize = 11.sp, color = palette.secondaryText)
                            }
                            Surface(
                                modifier = Modifier.size(30.dp),
                                shape = CircleShape,
                                color = when (themeId) {
                                    "nebula" -> palette.accent
                                    "orbit" -> palette.accent
                                    else -> palette.background
                                },
                            ) {}
                        }
                    }
                }
            },
        )
    }

    // ===== Messenger nickname: rename the other person for yourself =====
    if (showNicknameDialog) {
        AlertDialog(
            onDismissRequest = { showNicknameDialog = false },
            containerColor = palette.surface,
            titleContentColor = palette.primaryText,
            textContentColor = palette.secondaryText,
            title = { Text("Nickname") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Only you will see this name. The other person is never notified.",
                        fontSize = 12.sp,
                    )
                    OutlinedTextField(
                        value = nicknameDraft,
                        onValueChange = { if (it.length <= 60) nicknameDraft = it },
                        singleLine = true,
                        label = { Text("Name for ${state.conversationTitle ?: peerName}") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text("${nicknameDraft.length}/60", fontSize = 11.sp)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.setPeerNickname(nicknameDraft)
                    showNicknameDialog = false
                }) { Text("Save", color = palette.accent) }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        nicknameDraft = ""
                        vm.setPeerNickname("")
                        showNicknameDialog = false
                    }) { Text("Remove", color = palette.secondaryText) }
                    TextButton(onClick = { showNicknameDialog = false }) {
                        Text("Cancel", color = palette.secondaryText)
                    }
                }
            },
        )
    }

    // ===== Long-press action sheet (Reply / Forward / React / Translate) =====
    state.actionTarget?.let { target ->
        androidx.compose.material3.ModalBottomSheet(
            onDismissRequest = { vm.setActionTarget(null) },
            containerColor = palette.background,
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    listOf("❤️", "😂", "👍", "🔥").forEach { emoji ->
                        Surface(
                            shape = androidx.compose.foundation.shape.CircleShape,
                            color = palette.surface,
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
                ActionRow(palette, Icons.Default.Reply, "Reply") {
                    vm.setReplyTo(target)
                    vm.setActionTarget(null)
                }
                ActionRow(palette, Icons.Default.Share, "Forward") {
                    forwardingMessage = target
                    vm.setActionTarget(null)
                    vm.showForwardDialog(true)
                }
                if (target.type == "TEXT" && target.text != null) {
                    ActionRow(palette, Icons.Default.Translate, "Translate (HOLOCALL AI)") {
                        vm.translate(target)
                    }
                }
                if (!target.mine) {
                    ActionRow(palette, Icons.Default.Block, "Block user") {
                        vm.setActionTarget(null)
                        vm.blockPeer { }
                    }
                    var showReport by remember(target.id) { mutableStateOf(false) }
                    ActionRow(palette, Icons.Default.Flag, "Report user") {
                        showReport = true
                    }
                    if (showReport) {
                        var reason by remember(target.id) { mutableStateOf("") }
                        var type by remember(target.id) { mutableStateOf("HARASSMENT") }
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showReport = false },
                            containerColor = palette.surface,
                            titleContentColor = palette.primaryText,
                            textContentColor = palette.primaryText,
                            confirmButton = {
                                TextButton(onClick = {
                                    showReport = false
                                    vm.setActionTarget(null)
                                    vm.reportPeer(type, reason.ifBlank { null }) { }
                                }) { Text("Submit") }
                            },
                            dismissButton = { TextButton(onClick = { showReport = false }) { Text("Cancel") } },
                            title = { Text("Report user", color = palette.primaryText) },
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
                ActionRow(palette, Icons.Default.Close, "Cancel") {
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
            containerColor = palette.surface,
            titleContentColor = palette.primaryText,
            textContentColor = palette.primaryText,
            confirmButton = {},
            dismissButton = {},
            title = { Text("Forward to…", color = palette.primaryText) },
            text = {
                Column {
                    if (state.forwardTargets.isEmpty()) {
                        Text("No other conversations yet", color = palette.secondaryText)
                    } else {
                        state.forwardTargets.take(12).forEach { (convId, name) ->
                            Text(
                                name,
                                color = palette.primaryText,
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
            containerColor = palette.surface,
            titleContentColor = palette.primaryText,
            textContentColor = palette.primaryText,
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = { vm.clearAiResult() }) {
                    Text("OK", color = palette.accent)
                }
            },
            title = { Text("HOLOCALL AI", color = palette.primaryText) },
            text = {
                Column {
                    if (state.aiLoading) {
                        CircularProgressIndicator(color = palette.accent)
                    } else {
                        Text(state.aiResult ?: "", color = palette.primaryText)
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
    palette: ChatPalette,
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
        Icon(icon, null, tint = palette.accent)
        Spacer(Modifier.width(12.dp))
        Text(title, color = palette.primaryText)
    }
}

@Composable
private fun MessageBubble(
    message: ChatMessage,
    palette: ChatPalette,
    playing: Boolean,
    onPlayPause: () -> Unit,
    onOpenLocation: (Double, Double) -> Unit,
    imageAuthHeader: String,
    onDownloadAttachment: (ChatMessage, (java.io.File?, String?) -> Unit) -> Unit,
    onOpenPhoto: (ChatMessage) -> Unit,
    onOpenVideo: (java.io.File, ChatMessage) -> Unit,
    isGroup: Boolean,
    onLongPress: (ChatMessage) -> Unit,
    onTranscribe: (ChatMessage) -> Unit = {},
    voiceToolLoadingFor: String? = null,
) {
    val locale = LocalContext.current.resources.configuration.locales[0]
    val messageTextColor = if (message.mine) palette.outgoingText else palette.primaryText

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = if (message.mine) Alignment.End else Alignment.Start,
    ) {
        if (isGroup && !message.mine && message.senderName != null) {
            Text(
                text = message.senderName,
                style = MaterialTheme.typography.labelSmall,
                color = palette.accent,
                modifier = Modifier.padding(start = 12.dp, bottom = 2.dp),
            )
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val maxMessageWidth = minOf(maxWidth * 0.86f, 320.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = if (message.mine) Arrangement.End else Arrangement.Start,
            ) {
                if (message.type == "IMAGE") {
                    ImageMessage(
                        message = message,
                        palette = palette,
                        authHeader = imageAuthHeader,
                        maxWidth = maxMessageWidth,
                        locale = locale,
                        onOpenPhoto = onOpenPhoto,
                        onLongPress = onLongPress,
                    )
                } else {
                    val bubbleShape = RoundedCornerShape(
                        topStart = 18.dp,
                        topEnd = 18.dp,
                        bottomStart = if (message.mine) 18.dp else 5.dp,
                        bottomEnd = if (message.mine) 5.dp else 18.dp,
                    )
                    Surface(
                        modifier = Modifier
                            .widthIn(max = maxMessageWidth)
                            .combinedClickable(
                                onClick = {},
                                onLongClick = { onLongPress(message) },
                            ),
                        shape = bubbleShape,
                        color = if (message.mine) palette.outgoingBubble else palette.incomingBubble,
                        shadowElevation = 0.dp,
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        ) {
                            ReplyPreview(message, palette)
                            when (message.type) {
                                "AUDIO" -> AudioMessage(
                                    message = message,
                                    palette = palette,
                                    playing = playing,
                                    onPlayPause = onPlayPause,
                                    onTranscribe = { onTranscribe(message) },
                                    isTranscribing = voiceToolLoadingFor == message.id,
                                    contentColor = messageTextColor,
                                )
                                "LOCATION" -> Column(
                                    modifier = Modifier
                                        .padding(vertical = 4.dp)
                                        .clickable {
                                            val latitude = message.latitude
                                            val longitude = message.longitude
                                            if (latitude != null && longitude != null) {
                                                onOpenLocation(latitude, longitude)
                                            }
                                        },
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(
                                            Icons.Default.LocationOn,
                                            contentDescription = null,
                                            tint = palette.accent,
                                        )
                                        Spacer(Modifier.width(7.dp))
                                        Text(
                                            "${message.latitude ?: "—"}, ${message.longitude ?: "—"}",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = messageTextColor,
                                        )
                                    }
                                    Text(
                                        "Open map",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.accent,
                                        modifier = Modifier.padding(start = 31.dp, top = 2.dp),
                                    )
                                }
                                "FILE" -> AttachmentMessage(
                                    message = message,
                                    palette = palette,
                                    onDownload = onDownloadAttachment,
                                    onOpenVideo = onOpenVideo,
                                    contentColor = messageTextColor,
                                )
                                "SYSTEM" -> Text(
                                    message.text.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.secondaryText,
                                )
                                else -> Text(
                                    text = message.text.orEmpty(),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = messageTextColor,
                                )
                            }
                            MessageMeta(
                                message = message,
                                palette = palette,
                                locale = locale,
                                modifier = Modifier.align(
                                    if (message.mine) Alignment.End else Alignment.Start,
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (message.reactions.isNotEmpty()) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                message.reactions.values.distinct().forEach { reaction ->
                    Surface(
                        shape = CircleShape,
                        color = palette.surface,
                    ) {
                        Text(
                            reaction,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplyPreview(message: ChatMessage, palette: ChatPalette) {
    if (message.replyToId == null) return
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = palette.quotedReply,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .width(3.dp)
                    .height(38.dp)
                    .background(palette.accent),
            )
            Column(Modifier.padding(horizontal = 8.dp, vertical = 5.dp)) {
                Text(
                    message.replyToSender?.takeIf { it.isNotBlank() } ?: "Reply",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.accent,
                    maxLines = 1,
                )
                Text(
                    message.replyToPreview.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.secondaryText,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun MessageMeta(
    message: ChatMessage,
    palette: ChatPalette,
    locale: java.util.Locale,
    modifier: Modifier = Modifier,
) {
    // Wrap the timestamp/ticks instead of filling the row: `fillMaxWidth()` here
    // was what stretched a one-word "CV" bubble across two thirds of the screen.
    Row(
        modifier = modifier.padding(top = 2.dp),
        horizontalArrangement = Arrangement.End,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = formatBubbleTime(message.createdAt, locale),
            style = MaterialTheme.typography.labelSmall,
            color = if (message.mine) palette.outgoingText.copy(alpha = 0.72f) else palette.secondaryText,
        )
        if (message.mine) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (message.readAt != null) Icons.Default.DoneAll else Icons.Default.Done,
                contentDescription = if (message.readAt != null) "Seen" else "Sent",
                tint = if (message.readAt != null) palette.accent else palette.outgoingText.copy(alpha = 0.72f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
}

/**
 * Turn a stored media key into something the image loader can open.
 *
 * Previously only "db:" keys were resolved, so any other shape (a full https
 * URL, a local file kept for an optimistic send, a content:// URI) rendered as
 * "Photo unavailable". The key formats are kept exactly as the backend stores
 * them; nothing is re-encoded, so the original file quality is preserved.
 */
private fun resolveMediaUrl(key: String?): String? {
    val raw = key?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return when {
        raw.startsWith("db:") -> "${BuildConfig.API_BASE_URL}media/${raw.removePrefix("db:")}"
        raw.startsWith("http://") || raw.startsWith("https://") -> raw
        raw.startsWith("content://") || raw.startsWith("file:") -> raw
        else -> raw
    }
}

/** Private media (db:) needs the JWT header; public/local sources must not. */
private fun needsAuthHeader(key: String?): Boolean = key?.startsWith("db:") == true

@Composable
private fun ImageMessage(
    message: ChatMessage,
    palette: ChatPalette,
    authHeader: String,
    maxWidth: androidx.compose.ui.unit.Dp,
    locale: java.util.Locale,
    onOpenPhoto: (ChatMessage) -> Unit,
    onLongPress: (ChatMessage) -> Unit,
) {
    val context = LocalContext.current
    val mediaUrl = resolveMediaUrl(message.mediaStorageKey)
    val privateMedia = needsAuthHeader(message.mediaStorageKey)
    var retryIndex by remember(message.id, mediaUrl, authHeader) { mutableIntStateOf(0) }
    var aspectRatio by remember(message.id, mediaUrl) { mutableFloatStateOf(1f) }
    var imageLoaded by remember(message.id, mediaUrl, authHeader) { mutableStateOf(false) }
    var imageFailed by remember(message.id, mediaUrl, authHeader) { mutableStateOf(false) }
    val request = remember(mediaUrl, authHeader, retryIndex) {
        mediaUrl?.let { url ->
            coil.request.ImageRequest.Builder(context)
                .data(if (retryIndex == 0) url else "$url?retry=$retryIndex")
                .apply { if (privateMedia) addHeader("Authorization", authHeader) }
                // Keep the exact bytes the sender uploaded (no re-compression
                // of our own) and decode only to the bubble size, so a long
                // thread of big photos cannot exhaust RAM on low-end phones.
                // Decode to a bounded size: without this Coil decoded the
                // ORIGINAL bytes (a scanned CV can be 4000x3000), which hung the
                // bubble on a spinner and risked OOM on low-end phones. The
                // aspect ratio is preserved, so nothing is distorted.
                .size(1024, 1024)
                .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                .crossfade(false)
                .build()
        }
    }

    Column(Modifier.widthIn(max = maxWidth)) {
        ReplyPreview(message, palette)
        when {
            mediaUrl == null || request == null -> PhotoLoadError(
                palette = palette,
                message = "الصورة غير متاحة",
                onRetry = null,
                maxWidth = maxWidth,
            )
            imageFailed -> PhotoLoadError(
                palette = palette,
                message = "تعذّر تحميل الصورة",
                onRetry = {
                    retryIndex++
                    imageFailed = false
                    imageLoaded = false
                },
                maxWidth = maxWidth,
            )
            else -> {
                // WhatsApp/Messenger behaviour: the bubble IS the picture.
                // Width is capped and the height follows the REAL aspect ratio
                // of the file (never a forced height), so a portrait photo stays
                // portrait and a landscape photo stays landscape — with no black
                // letterbox around it and no stretched pixels.
                // Messenger-sized preview: a photo is part of the thread, not a
                // full-screen element. The height follows the real aspect ratio,
                // so nothing is cropped, stretched or letterboxed.
                val widthCap = maxWidth.coerceAtMost(232.dp)
                Box(
                    modifier = Modifier
                        .widthIn(max = widthCap)
                        .sizeIn(maxHeight = 280.dp)
                        .aspectRatio(
                            if (aspectRatio.isFinite() && aspectRatio > 0.05f) aspectRatio else 1.333f,
                            matchHeightConstraintsFirst = aspectRatio < 1f,
                        )
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (imageLoaded) Color.Transparent else palette.mediaPlaceholder)
                        .combinedClickable(
                            enabled = imageLoaded,
                            onClick = { onOpenPhoto(message) },
                            onLongClick = { onLongPress(message) },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                coil.compose.AsyncImage(
                    model = request,
                    contentDescription = "Shared photo. Tap to view full size.",
                    contentScale = ContentScale.Fit,
                    onState = { state ->
                        when (state) {
                            is coil.compose.AsyncImagePainter.State.Success -> {
                                imageLoaded = true
                                val size = state.painter.intrinsicSize
                                if (size.width.isFinite() && size.height.isFinite() &&
                                    size.width > 0f && size.height > 0f
                                ) {
                                    val loadedAspectRatio = size.width / size.height
                                    if (aspectRatio != loadedAspectRatio) aspectRatio = loadedAspectRatio
                                }
                            }
                            is coil.compose.AsyncImagePainter.State.Error -> {
                                imageLoaded = false
                                imageFailed = true
                            }
                            else -> imageLoaded = false
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
                if (!imageLoaded) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = palette.accent,
                            strokeWidth = 2.dp,
                        )
                    }
                }
                }
            }
        }
        MessageMeta(message, palette, locale)
    }
}

@Composable
private fun PhotoLoadError(
    palette: ChatPalette,
    message: String,
    onRetry: (() -> Unit)?,
    maxWidth: androidx.compose.ui.unit.Dp,
) {
    Row(
        modifier = Modifier
            .widthIn(max = maxWidth)
            .clip(RoundedCornerShape(12.dp))
            .background(palette.mediaPlaceholder)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.Default.BrokenImage, contentDescription = null, tint = palette.secondaryText)
        Text(message, style = MaterialTheme.typography.bodySmall, color = palette.primaryText)
        if (onRetry != null) {
            TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)) {
                Text("إعادة المحاولة", style = MaterialTheme.typography.labelMedium, color = palette.accent)
            }
        }
    }
}

@Composable
private fun AudioMessage(
    message: ChatMessage,
    palette: ChatPalette,
    playing: Boolean,
    onPlayPause: () -> Unit,
    onTranscribe: () -> Unit,
    isTranscribing: Boolean,
    contentColor: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPlayPause, modifier = Modifier.size(40.dp)) {
            Icon(
                if (playing) Icons.Default.Pause else Icons.Default.PlayArrow,
                contentDescription = if (playing) "Pause voice message" else "Play voice message",
                tint = palette.accent,
            )
        }
        Spacer(Modifier.width(3.dp))
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf(10, 17, 12, 22, 15, 19, 9, 16, 11).forEach { height ->
                Box(
                    Modifier
                        .width(3.dp)
                        .height(height.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(contentColor.copy(alpha = 0.48f)),
                )
            }
            Spacer(Modifier.width(3.dp))
            Text(
                "${message.durationSec ?: 0}\"",
                style = MaterialTheme.typography.labelSmall,
                color = palette.secondaryText,
            )
        }
        if (isTranscribing) {
            CircularProgressIndicator(Modifier.size(16.dp), color = palette.accent, strokeWidth = 2.dp)
        } else {
            TextButton(
                onClick = onTranscribe,
                contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp),
            ) {
                Text("Aa", style = MaterialTheme.typography.labelMedium, color = palette.accent)
            }
        }
    }
}

@Composable
private fun AttachmentMessage(
    message: ChatMessage,
    palette: ChatPalette,
    onDownload: (ChatMessage, (java.io.File?, String?) -> Unit) -> Unit,
    onOpenVideo: (java.io.File, ChatMessage) -> Unit,
    contentColor: Color,
) {
    val context = LocalContext.current
    val isVideo = message.mediaMimeType?.startsWith("video/") == true ||
        message.mediaMimeType.isNullOrBlank() && message.text?.startsWith("video:") == true
    var downloading by remember(message.id) { mutableStateOf(false) }

    val openAttachment = {
        if (!downloading) {
            downloading = true
            onDownload(message) { file, error ->
                downloading = false
                if (file == null) {
                    android.widget.Toast.makeText(
                        context,
                        error ?: "Couldn't download this attachment",
                        android.widget.Toast.LENGTH_LONG,
                    ).show()
                } else if (isVideo) {
                    onOpenVideo(file, message)
                } else {
                    runCatching {
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file,
                        )
                        val mime = message.mediaMimeType ?: "application/octet-stream"
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, mime)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            },
                        )
                    }.onFailure {
                        file.delete()
                        android.widget.Toast.makeText(
                            context,
                            "No app can open this file type",
                            android.widget.Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    if (isVideo) {
        Column(Modifier.widthIn(max = 280.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.mediaPlaceholder)
                    .clickable(onClick = openAttachment),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Default.PlayCircleFilled,
                    contentDescription = "Play video",
                    tint = palette.accent,
                    modifier = Modifier.size(54.dp),
                )
                if (downloading) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.BottomEnd).padding(10.dp).size(20.dp),
                        color = palette.accent,
                        strokeWidth = 2.dp,
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = openAttachment)
                    .padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        message.mediaFileName ?: "Video",
                        style = MaterialTheme.typography.bodyMedium,
                        color = contentColor,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    )
                    Text(
                        attachmentDetails(context, message),
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.secondaryText,
                    )
                }
                if (downloading) CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
            }
        }
    } else {
        Row(
            modifier = Modifier
                .widthIn(max = 280.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable(onClick = openAttachment)
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = palette.accent)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    message.mediaFileName ?: "File attachment",
                    style = MaterialTheme.typography.bodyMedium,
                    color = contentColor,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                Text(
                    attachmentDetails(context, message),
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.secondaryText,
                )
            }
            if (downloading) {
                CircularProgressIndicator(Modifier.size(18.dp), color = palette.accent, strokeWidth = 2.dp)
            } else {
                Icon(Icons.Default.Download, contentDescription = "Download file", tint = palette.secondaryText)
            }
        }
    }
}

private fun attachmentDetails(context: android.content.Context, message: ChatMessage): String {
    val sizeBytes = message.mediaSizeBytes
    val size = sizeBytes?.takeIf { it > 0 }
        ?.let { android.text.format.Formatter.formatShortFileSize(context, it.toLong()) }
    val type = message.mediaMimeType?.substringAfter('/')?.uppercase()
    return listOfNotNull(type, size).joinToString(" · ").ifBlank { "Tap to open" }
}

@Composable
private fun PhotoViewerDialog(
    message: ChatMessage,
    authHeader: String,
    palette: ChatPalette,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val mediaUrl = resolveMediaUrl(message.mediaStorageKey)
    val privateMedia = needsAuthHeader(message.mediaStorageKey)
    var failed by remember(message.id, mediaUrl) { mutableStateOf(false) }
    var zoom by remember(mediaUrl) { mutableFloatStateOf(1f) }
    var pan by remember(mediaUrl) { mutableStateOf(Offset.Zero) }
    val request = remember(mediaUrl, authHeader) {
        mediaUrl?.let { url ->
            coil.request.ImageRequest.Builder(context)
                .data(url)
                .apply { if (privateMedia) addHeader("Authorization", authHeader) }
                // Full-screen viewing keeps the decoded bitmap cached so pinch
                // zoom stays sharp instead of re-downloading on every gesture.
                .memoryCachePolicy(coil.request.CachePolicy.ENABLED)
                .diskCachePolicy(coil.request.CachePolicy.ENABLED)
                .build()
        }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            if (request != null && !failed) {
                coil.compose.AsyncImage(
                    model = request,
                    contentDescription = message.mediaFileName ?: "Photo",
                    contentScale = ContentScale.Fit,
                    onState = { state ->
                        if (state is coil.compose.AsyncImagePainter.State.Error) failed = true
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 8.dp)
                        .graphicsLayer {
                            scaleX = zoom
                            scaleY = zoom
                            translationX = pan.x
                            translationY = pan.y
                        }
                        .pointerInput(mediaUrl) {
                            // Pinch to zoom (1x..5x) and drag to pan the zoomed
                            // photo, exactly like the system gallery.
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                val next = (zoom * zoomChange).coerceIn(1f, 5f)
                                zoom = next
                                pan = if (next <= 1.01f) Offset.Zero else pan + panChange
                            }
                        }
                        .pointerInput(mediaUrl) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (zoom > 1.2f) {
                                        zoom = 1f
                                        pan = Offset.Zero
                                    } else {
                                        zoom = 2.5f
                                    }
                                },
                                onTap = { if (zoom <= 1.01f) onDismiss() },
                            )
                        },
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.BrokenImage,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.8f),
                        modifier = Modifier.size(36.dp),
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Photo couldn't load",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Check your connection and try again",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }

            // Header: file name + close button, over a soft gradient.
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.35f))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    message.mediaFileName ?: "Photo",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close photo", tint = Color.White)
                }
            }
            if (zoom > 1.01f) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomCenter).padding(14.dp),
                    shape = CircleShape,
                    color = Color.Black.copy(alpha = 0.45f),
                ) {
                    Text(
                        "${"%.1f".format(zoom)}× zoom · double tap to reset",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun VideoViewerDialog(
    file: java.io.File,
    title: String,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val videoView = remember(file) {
        android.widget.VideoView(context).apply {
            val controller = android.widget.MediaController(context)
            setMediaController(controller)
            controller.setAnchorView(this)
            setVideoURI(Uri.fromFile(file))
            setOnPreparedListener { player ->
                player.isLooping = false
                start()
            }
        }
    }
    DisposableEffect(videoView) {
        onDispose { runCatching { videoView.stopPlayback() } }
    }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleSmall,
                    color = Color.White,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close video", tint = Color.White)
                }
            }
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { videoView },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f),
            )
        }
    }
}


private fun formatBubbleTime(iso: String, locale: java.util.Locale): String = runCatching {
    java.time.OffsetDateTime.parse(iso).format(
        java.time.format.DateTimeFormatter.ofLocalizedTime(java.time.format.FormatStyle.SHORT)
            .withLocale(locale),
    )
}.getOrDefault("")

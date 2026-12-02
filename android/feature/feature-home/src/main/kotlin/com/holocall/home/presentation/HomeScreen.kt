@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.home.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.holocall.design.theme.HolocallColors
import com.holocall.home.data.ContactItem

/**
 * HOLOCALL Home Screen
 * Shows user's avatar, quick actions, and recent contacts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    selectedTab: String = com.holocall.design.components.NavTabs.HOME,
    onNavigateTab: (String) -> Unit = {},
    onNavigateToContacts: () -> Unit,
    onOpenMoments: () -> Unit = {},
    onNavigateToCalls: () -> Unit,
    onNavigateToMessages: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onOpenConversation: (conversationId: String, peerId: String, peerName: String) -> Unit,
    onStartCall: (contactId: String, callMode: String) -> Unit,
    viewModel: HomeViewModel? = null,
) {
    val homeState by viewModel?.homeState?.collectAsState() ?: remember {
        mutableStateOf(HomeState.Loading)
    }
    // Call-mode chooser (product requirement): the caller picks Standard
    // Video / 3D Human / AR Presence per call — never forced.
    var pendingContactId by remember { mutableStateOf<String?>(null) }
    // Messenger-style chat search (client-side filter over REAL conversations).
    var chatQuery by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        "HOLOCALL",
                        style = MaterialTheme.typography.titleLarge,
                        color = HolocallColors.PrimaryBlue,
                    )
                },
                actions = {
                    // 3D presence (crown = your hologram, per the design ref) → Profile
                    IconButton(onClick = onNavigateToProfile) {
                        Icon(
                            Icons.Default.ViewInAr,
                            contentDescription = "3D presence",
                            tint = HolocallColors.PrimaryPurple,
                        )
                    }
                    // New chat → Contacts
                    IconButton(onClick = onNavigateToContacts) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = "New chat",
                            tint = HolocallColors.PrimaryBlue,
                        )
                    }
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(
                            Icons.Default.Settings,
                            contentDescription = "Settings",
                            tint = HolocallColors.TextPrimary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
        bottomBar = {
            com.holocall.design.components.HolocallNavBar(
                selectedTab = selectedTab,
                onNavigateTab = onNavigateTab,
                unreadMessages = if (homeState is HomeState.Success)
                    (homeState as HomeState.Success).data.chats.sumOf { it.unreadCount } else 0,
            )
        },
    ) { paddingValues ->
        when (homeState) {
            is HomeState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                }
            }
            is HomeState.Error -> {
                val error = (homeState as HomeState.Error).message
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = error,
                        color = HolocallColors.Error,
                        style = MaterialTheme.typography.bodyLarge,
                        textAlign = TextAlign.Center,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = { viewModel?.loadHomeData() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = HolocallColors.PrimaryBlue,
                        ),
                    ) {
                        Text("Retry")
                    }
                }
            }
            is HomeState.Success -> {
                val data = (homeState as HomeState.Success).data
                var chipFilter by remember { mutableStateOf("ALL") }
                val visibleChats = data.chats.filter { row ->
                    val q = chatQuery.isBlank() || row.peerName.contains(chatQuery, ignoreCase = true)
                    val f = when (chipFilter) {
                        "Friends" -> !row.isGroup
                        "Groups" -> row.isGroup
                        "Channels" -> false // no channel accounts exist yet — honest empty state
                        else -> true
                    }
                    q && f
                }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    // ===== Messenger-style CHATS (the home IS the chat list) =====
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Chats",
                                style = MaterialTheme.typography.titleLarge,
                                color = HolocallColors.TextPrimary,
                            )
                            TextButton(onClick = onNavigateToContacts) {
                                Text("Add Friend", color = HolocallColors.PrimaryBlue)
                            }
                        }
                        // Search chats
                        OutlinedTextField(
                            value = chatQuery,
                            onValueChange = { chatQuery = it },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Search chats…", color = HolocallColors.TextSecondary) },
                            leadingIcon = { Icon(Icons.Default.Search, null, tint = HolocallColors.TextSecondary) },
                            singleLine = true,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = HolocallColors.PrimaryBlue,
                                unfocusedBorderColor = HolocallColors.Divider,
                            ),
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                    }

                    // Filter chips: All / Friends / Groups / Channels (per design ref)
                    item(key = "chips") {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("ALL", "Friends", "Groups", "Channels").forEach { chip ->
                                androidx.compose.material3.FilterChip(
                                    selected = chipFilter == chip,
                                    onClick = { chipFilter = chip },
                                    label = { Text(chip) },
                                    colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
                                        containerColor = HolocallColors.SurfaceCard,
                                        selectedContainerColor = HolocallColors.PrimaryBlue,
                                        labelColor = HolocallColors.TextSecondary,
                                        selectedLabelColor = HolocallColors.TextPrimary,
                                    ),
                                )
                            }
                        }
                    }

                    if (data.chats.isEmpty()) {
                        item {
                            Column(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    Icons.Default.ChatBubbleOutline,
                                    null,
                                    modifier = Modifier.size(56.dp),
                                    tint = HolocallColors.TextSecondary,
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    "لا توجد محادثات بعد\nNo chats yet — add a friend to start",
                                    color = HolocallColors.TextSecondary,
                                    textAlign = TextAlign.Center,
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = onNavigateToContacts,
                                    colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
                                ) {
                                    Icon(Icons.Default.PersonAdd, null)
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Find Friends")
                                }
                            }
                        }
                    }

                    // ===== HOLO MOMENTS row: real 24h stories (add + friends) =====
                    if (data.moments.isNotEmpty()) {
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(14.dp),
                            ) {
                                // Add moment
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        shape = androidx.compose.foundation.shape.CircleShape,
                                        color = HolocallColors.SurfaceCard,
                                        modifier = Modifier.clickable { onOpenMoments() },
                                    ) {
                                        Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) {
                                            Icon(
                                                Icons.Default.Add,
                                                null,
                                                tint = HolocallColors.PrimaryBlue,
                                            )
                                        }
                                    }
                                    Text("Your moment", color = HolocallColors.TextSecondary, fontSize = 10.sp, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                                data.moments.take(6).forEach { moment ->
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Surface(
                                            shape = androidx.compose.foundation.shape.CircleShape,
                                            color = if (moment.viewedByMe) HolocallColors.Divider else HolocallColors.PrimaryBlue,
                                            modifier = Modifier.clickable { onOpenMoments() },
                                        ) {
                                            Box(Modifier.padding(3.dp)) {
                                                val photoUrl = moment.user?.profile?.profileImageKey
                                                    ?.takeIf { it.startsWith("db:") }
                                                    ?.let {
                                                        "https://holocall-backend.vercel.app/api/v1/media/${it.removePrefix("db:")}"
                                                    }
                                                if (photoUrl != null) {
                                                    coil.compose.AsyncImage(
                                                        model = photoUrl,
                                                        contentDescription = null,
                                                        contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                                        modifier = Modifier
                                                            .size(50.dp)
                                                            .clip(androidx.compose.foundation.shape.CircleShape),
                                                    )
                                                } else {
                                                    Surface(
                                                        shape = androidx.compose.foundation.shape.CircleShape,
                                                        color = HolocallColors.SecondaryBackground,
                                                    ) {
                                                        Box(Modifier.size(50.dp), contentAlignment = Alignment.Center) {
                                                            Text(
                                                                (moment.user?.displayName
                                                                    ?: moment.user?.username
                                                                    ?: "?").take(1).uppercase(),
                                                                color = HolocallColors.PrimaryBlue,
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        Text(
                                            moment.user?.displayName ?: moment.user?.username ?: "",
                                            color = HolocallColors.TextSecondary,
                                            fontSize = 10.sp,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (data.chats.isNotEmpty() && visibleChats.isEmpty()) {
                        item {
                            Text(
                                "No chats match \"$chatQuery\"",
                                color = HolocallColors.TextSecondary,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 24.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }

                    items(visibleChats) { chat ->
                        ChatRowItem(
                            chat = chat,
                            onClick = { onOpenConversation(chat.conversationId, chat.peerId, chat.peerName) },
                        )
                    }

                    // ===== Recent contacts (call-focused, below chats) =====
                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Contacts",
                                style = MaterialTheme.typography.titleMedium,
                                color = HolocallColors.TextPrimary,
                            )
                            TextButton(onClick = onNavigateToContacts) {
                                Text("See All", color = HolocallColors.PrimaryBlue)
                            }
                        }
                    }
                    items(data.recentContacts) { contact ->
                        ContactListItem(
                            contact = contact,
                            onCallClick = { pendingContactId = contact.id },
                            onMessageClick = { /* Navigate to conversation */ },
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                }
            }
        }
    }

    // Call-mode chooser (product requirement #2) + call-start error surface.
    pendingContactId?.let { contactId ->
        com.holocall.design.components.CallModeChooserDialog(
            onDismiss = { pendingContactId = null },
            onSelect = { mode ->
                pendingContactId = null
                onStartCall(contactId, mode)
            },
        )
    }
    val toastContext = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel?.callError?.collect { message ->
            android.widget.Toast.makeText(toastContext, message, android.widget.Toast.LENGTH_LONG).show()
        }
    }
}

@Composable
private fun ChatRowItem(
    chat: HomeChatRow,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Real profile photo when the peer uploaded one; initial otherwise.
        val mediaUrl = chat.peerProfileImage?.takeIf { it.startsWith("db:") }
            ?.let { "https://holocall-backend.vercel.app/api/v1/media/${it.removePrefix("db:")}" }
        if (mediaUrl != null) {
            coil.compose.AsyncImage(
                model = mediaUrl,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .size(52.dp)
                    .clip(androidx.compose.foundation.shape.CircleShape),
            )
        } else {
            Surface(
                shape = androidx.compose.foundation.shape.CircleShape,
                color = HolocallColors.PrimaryBlue.copy(alpha = 0.25f),
            ) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    Text(
                        chat.peerName.take(1).uppercase(),
                        color = HolocallColors.PrimaryBlue,
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                chat.peerName,
                style = MaterialTheme.typography.bodyLarge,
                color = HolocallColors.TextPrimary,
            )
            Text(
                text = when (chat.lastMessageType) {
                    "AUDIO" -> "🎤 Voice message"
                    "LOCATION" -> "📍 Location"
                    "IMAGE" -> "📷 Photo"
                    "FILE" -> "📎 File"
                    null -> "Tap to start chatting"
                    else -> chat.lastMessageContent?.takeIf { it.isNotBlank() } ?: "Message"
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (chat.unreadCount > 0) HolocallColors.TextPrimary else HolocallColors.TextSecondary,
                maxLines = 1,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            chat.lastMessageTime?.let { t ->
                Text(
                    formatChatTime(t),
                    style = MaterialTheme.typography.labelSmall,
                    color = HolocallColors.TextSecondary,
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            if (chat.unreadCount > 0) {
                Surface(
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(10.dp),
                    color = HolocallColors.PrimaryBlue,
                ) {
                    Text(
                        chat.unreadCount.toString(),
                        color = HolocallColors.TextPrimary,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

/** ISO → Messenger-style time label (HH:mm today, weekday this week, date). */
private fun formatChatTime(iso: String): String = runCatching {
    val instant = java.time.Instant.parse(iso)
    val local = java.time.LocalDateTime.ofInstant(instant, java.time.ZoneId.systemDefault())
    val today = java.time.LocalDate.now()
    val d = local.toLocalDate()
    when {
        d == today -> local.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
        d.isAfter(today.minusDays(7)) -> local.format(java.time.format.DateTimeFormatter.ofPattern("EEE"))
        else -> local.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM"))
    }
}.getOrDefault("")

@Composable
private fun ContactListItem(
    contact: ContactItem,
    onCallClick: () -> Unit,
    onMessageClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = HolocallColors.SurfaceCard,
        ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // Avatar
            Surface(
                modifier = Modifier.size(48.dp),
                shape = MaterialTheme.shapes.small,
                color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.Person,
                        contentDescription = null,
                        tint = HolocallColors.PrimaryBlue,
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            // Name and status
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contact.displayName ?: contact.username,
                    style = MaterialTheme.typography.bodyLarge,
                    color = HolocallColors.TextPrimary,
                )
                Text(
                    text = if (contact.isOnline) "Online" else "Offline",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (contact.isOnline) HolocallColors.Success else HolocallColors.TextSecondary,
                )
            }

            // Action buttons
            IconButton(onClick = onMessageClick) {
                Icon(
                    Icons.Default.Message,
                    contentDescription = "Message",
                    tint = HolocallColors.TextSecondary,
                )
            }

            IconButton(onClick = onCallClick) {
                Icon(
                    Icons.Default.Phone,
                    contentDescription = "Call",
                    tint = HolocallColors.PrimaryBlue,
                )
            }
        }
    }
}

@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.home.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.request.ImageRequest
import com.holocall.design.components.HolocallNavBar
import com.holocall.design.components.NavTabs
import com.holocall.design.theme.HolocallColors
import com.holocall.network.BuildConfig
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** A fast, chat-first home screen matching the supplied dark neon reference. */
@Composable
fun HomeScreen(
    selectedTab: String = NavTabs.HOME,
    onNavigateTab: (String) -> Unit = {},
    onNavigateToContacts: () -> Unit,
    onOpenMoments: () -> Unit = {},
    onOpenAiCompanion: () -> Unit = {},
    onOpenPublicProfile: (userId: String) -> Unit = {},
    onNavigateToProfile: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onOpenConversation: (conversationId: String, peerId: String, peerName: String) -> Unit,
    viewModel: HomeViewModel? = null,
) {
    val homeState by viewModel?.homeState?.collectAsState() ?: remember {
        mutableStateOf<HomeState>(HomeState.Loading)
    }
    val authHeader by viewModel?.authHeader?.collectAsState() ?: remember {
        mutableStateOf("")
    }
    var chatQuery by remember { mutableStateOf("") }
    var menuExpanded by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "HOLOCALL",
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                        ),
                        color = HolocallColors.TextPrimary,
                    )
                },
                actions = {
                    IconButton(onClick = onNavigateToProfile) {
                        Icon(
                            Icons.Default.AccountCircle,
                            contentDescription = "Profile",
                            tint = HolocallColors.PrimaryBlue,
                        )
                    }
                    IconButton(onClick = onNavigateToContacts) {
                        Icon(Icons.Default.Edit, contentDescription = "New chat", tint = HolocallColors.PrimaryBlue)
                    }
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More", tint = HolocallColors.TextSecondary)
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("Moments", color = HolocallColors.TextPrimary) },
                                onClick = { menuExpanded = false; onOpenMoments() },
                            )
                            DropdownMenuItem(
                                text = { Text("Settings", color = HolocallColors.TextPrimary) },
                                onClick = { menuExpanded = false; onNavigateToSettings() },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = HolocallColors.PrimaryBackground),
            )
        },
        bottomBar = {
            HolocallNavBar(
                selectedTab = selectedTab,
                onNavigateTab = onNavigateTab,
                unreadMessages = (homeState as? HomeState.Success)?.data?.chats?.sumOf { it.unreadCount } ?: 0,
            )
        },
        containerColor = HolocallColors.PrimaryBackground,
    ) { paddingValues ->
        when (val state = homeState) {
            HomeState.Loading -> LoadingChatList(Modifier.fillMaxSize().padding(paddingValues))
            is HomeState.Error -> ErrorHome(
                message = state.message,
                onRetry = { viewModel?.loadHomeData() },
                modifier = Modifier.fillMaxSize().padding(paddingValues),
            )
            is HomeState.Success -> {
                val data = state.data
                var chipFilter by remember { mutableStateOf("All") }
                val visibleChats = remember(data.chats, chatQuery, chipFilter) {
                    data.chats.filter { chat ->
                        val matchesQuery = chatQuery.isBlank() || chat.peerName.contains(chatQuery.trim(), ignoreCase = true)
                        val matchesFilter = when (chipFilter) {
                            "Friends" -> !chat.isGroup
                            "Groups" -> chat.isGroup
                            "Channels" -> false // No channel conversations are exposed by the API yet.
                            else -> true
                        }
                        matchesQuery && matchesFilter
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(paddingValues),
                    contentPadding = PaddingValues(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    item(key = "chat-search") {
                        TextField(
                            value = chatQuery,
                            onValueChange = { chatQuery = it },
                            modifier = Modifier.fillMaxWidth().height(54.dp),
                            placeholder = { Text("Search chats…", color = HolocallColors.TextSecondary) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = HolocallColors.TextSecondary) },
                            singleLine = true,
                            shape = RoundedCornerShape(28.dp),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = HolocallColors.SecondaryBackground,
                                unfocusedContainerColor = HolocallColors.SecondaryBackground,
                                disabledContainerColor = HolocallColors.SecondaryBackground,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                focusedTextColor = HolocallColors.TextPrimary,
                                unfocusedTextColor = HolocallColors.TextPrimary,
                                cursorColor = HolocallColors.PrimaryBlue,
                            ),
                        )
                        Spacer(Modifier.height(12.dp))
                    }
                    item(key = "chat-filters") {
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            listOf("All", "Friends", "Groups", "Channels").forEach { filter ->
                                FilterChip(
                                    selected = chipFilter == filter,
                                    onClick = { chipFilter = filter },
                                    label = { Text(filter, maxLines = 1) },
                                    shape = RoundedCornerShape(22.dp),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = chipFilter == filter,
                                        borderColor = HolocallColors.Divider,
                                        selectedBorderColor = HolocallColors.PrimaryBlue,
                                    ),
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = HolocallColors.SecondaryBackground,
                                        selectedContainerColor = HolocallColors.PrimaryBlue,
                                        labelColor = HolocallColors.TextSecondary,
                                        selectedLabelColor = Color.White,
                                    ),
                                )
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    item(key = "ai-companion") {
                        // SYSTEM A entry — a digital entity, visually distinct from
                        // the real contacts below (SYSTEM B lives inside calls).
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(HolocallColors.SecondaryBackground)
                                .clickable(onClick = onOpenAiCompanion)
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(CircleShape)
                                    .background(HolocallColors.PrimaryPurple.copy(alpha = 0.20f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Default.Face,
                                    contentDescription = null,
                                    tint = HolocallColors.PrimaryPurple,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "HOLOCALL AI",
                                    color = HolocallColors.TextPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    "مساعد رقمي بشخصية 3D — ليس جهة اتصال حقيقية",
                                    color = HolocallColors.TextSecondary,
                                    fontSize = 11.sp,
                                )
                            }
                            Icon(
                                Icons.Default.KeyboardArrowRight,
                                contentDescription = null,
                                tint = HolocallColors.TextSecondary,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    item(key = "moments-heading") {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("MOMENTS & FRIENDS", color = HolocallColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                Text("Your real contacts, ready to connect", color = HolocallColors.TextSecondary, fontSize = 11.sp)
                            }
                            Text(
                                "Moments",
                                color = HolocallColors.PrimaryBlue,
                                fontSize = 12.sp,
                                modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = onOpenMoments).padding(8.dp),
                            )
                        }
                    }
                    item(key = "moments-people") {
                        LazyRow(
                            contentPadding = PaddingValues(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            item(key = "my-moments") {
                                PresenceBubble(
                                    label = "Your story",
                                    profileImageKey = null,
                                    authHeader = authHeader,
                                    isOnline = false,
                                    isSelf = true,
                                    onClick = onOpenMoments,
                                )
                            }
                            items(data.recentContacts, key = { it.id }) { contact ->
                                PresenceBubble(
                                    label = contact.displayName ?: contact.username,
                                    profileImageKey = contact.profileImageKey,
                                    authHeader = authHeader,
                                    isOnline = contact.isOnline,
                                    onClick = { onOpenPublicProfile(contact.id) },
                                )
                            }
                        }
                    }

                    if (data.fromCache) {
                        item(key = "offline-banner") {
                            Text(
                                "Showing saved profile while reconnecting…",
                                color = HolocallColors.TextSecondary,
                                fontSize = 11.sp,
                                modifier = Modifier.padding(vertical = 5.dp),
                            )
                        }
                    }

                    if (data.chats.isEmpty()) {
                        item(key = "empty-chats") {
                            EmptyChats(onFindFriends = onNavigateToContacts)
                        }
                    } else if (visibleChats.isEmpty()) {
                        item(key = "no-matches") {
                            Text(
                                "No chats match “$chatQuery”",
                                color = HolocallColors.TextSecondary,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
                            )
                        }
                    } else {
                        items(visibleChats, key = { it.conversationId }) { chat ->
                            ChatRowItem(
                                chat = chat,
                                authHeader = authHeader,
                                onClick = { onOpenConversation(chat.conversationId, chat.peerId, chat.peerName) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PresenceBubble(
    label: String,
    profileImageKey: String?,
    authHeader: String,
    isOnline: Boolean,
    isSelf: Boolean = false,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val mediaId = profileImageKey
        ?.takeIf { it.startsWith("db:") }
        ?.removePrefix("db:")
        ?.takeIf { it.isNotBlank() }
    val mediaUrl = mediaId?.let { "${BuildConfig.API_BASE_URL}media/$it" }
    val imageRequest = remember(mediaUrl, authHeader) {
        mediaUrl?.takeIf { authHeader.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .addHeader("Authorization", authHeader)
                .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                .crossfade(false)
                .size(128, 128)
                .build()
        }
    }

    Column(
        modifier = Modifier.width(66.dp).clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box {
            Surface(
                modifier = Modifier.size(60.dp),
                shape = CircleShape,
                color = HolocallColors.SecondaryBackground,
                border = androidx.compose.foundation.BorderStroke(
                    2.dp,
                    if (isOnline || isSelf) HolocallColors.PrimaryBlue else HolocallColors.Divider,
                ),
            ) {
                Box(Modifier.fillMaxSize().padding(3.dp).clip(CircleShape), contentAlignment = Alignment.Center) {
                    if (imageRequest != null) {
                        coil.compose.AsyncImage(
                            model = imageRequest,
                            contentDescription = "$label profile photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                        )
                    } else if (isSelf) {
                        Icon(Icons.Default.Add, contentDescription = "Open Moments", tint = HolocallColors.PrimaryBlue)
                    } else {
                        Text(
                            label.take(1).uppercase(),
                            color = HolocallColors.PrimaryBlue,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
            if (isOnline) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).size(13.dp),
                    shape = CircleShape,
                    color = HolocallColors.Success,
                    border = androidx.compose.foundation.BorderStroke(2.dp, HolocallColors.PrimaryBackground),
                ) {}
            } else if (isSelf) {
                Surface(
                    modifier = Modifier.align(Alignment.BottomEnd).size(18.dp),
                    shape = CircleShape,
                    color = HolocallColors.PrimaryPurple,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        Text(
            text = label,
            color = HolocallColors.TextSecondary,
            fontSize = 10.sp,
            maxLines = 1,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun LoadingChatList(modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(28.dp),
            color = HolocallColors.SecondaryBackground,
        ) {}
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            repeat(4) { index ->
                Surface(
                    modifier = Modifier.width(if (index == 0) 58.dp else 76.dp).height(34.dp),
                    shape = RoundedCornerShape(20.dp),
                    color = HolocallColors.SecondaryBackground,
                ) {}
            }
        }
        Spacer(Modifier.height(10.dp))
        repeat(6) { index ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(Modifier.size(52.dp), shape = CircleShape, color = HolocallColors.SurfaceCard) {}
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Surface(Modifier.fillMaxWidth(if (index % 2 == 0) 0.45f else 0.36f).height(14.dp), RoundedCornerShape(8.dp), color = HolocallColors.SurfaceCard) {}
                    Surface(Modifier.fillMaxWidth(0.72f).height(11.dp), RoundedCornerShape(8.dp), color = HolocallColors.SurfaceCard) {}
                }
            }
        }
    }
}

@Composable
private fun ErrorHome(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(Icons.Default.ChatBubbleOutline, null, tint = HolocallColors.TextSecondary, modifier = Modifier.size(48.dp))
        Spacer(Modifier.height(12.dp))
        Text(message, color = HolocallColors.TextSecondary, textAlign = TextAlign.Center)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry, colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue)) {
            Text("Retry")
        }
    }
}

@Composable
private fun EmptyChats(onFindFriends: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 64.dp, bottom = 36.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Surface(shape = CircleShape, color = HolocallColors.SurfaceCard) {
            Box(Modifier.size(74.dp), contentAlignment = Alignment.Center) {
                Icon(Icons.Default.ChatBubbleOutline, null, tint = HolocallColors.PrimaryBlue, modifier = Modifier.size(34.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        Text("No chats yet", color = HolocallColors.TextPrimary, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(5.dp))
        Text(
            "Add a friend to start a conversation.",
            color = HolocallColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(18.dp))
        Button(
            onClick = onFindFriends,
            shape = RoundedCornerShape(24.dp),
            colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
        ) {
            Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("Find Friends")
        }
    }
}

@Composable
private fun ChatRowItem(
    chat: HomeChatRow,
    authHeader: String,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val mediaId = chat.peerProfileImage?.takeIf { it.startsWith("db:") }?.removePrefix("db:")?.takeIf { it.isNotBlank() }
    val mediaUrl = mediaId?.let { "${BuildConfig.API_BASE_URL}media/$it" }
    val imageRequest = remember(mediaUrl, authHeader) {
        mediaUrl?.takeIf { authHeader.isNotBlank() }?.let { url ->
            ImageRequest.Builder(context)
                .data(url)
                .addHeader("Authorization", authHeader)
                .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                .crossfade(false)
                .size(112, 112)
                .build()
        }
    }

    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                if (imageRequest != null) {
                    coil.compose.AsyncImage(
                        model = imageRequest,
                        contentDescription = "${chat.peerName} profile photo",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(52.dp).clip(CircleShape),
                    )
                } else {
                    Surface(
                        modifier = Modifier.size(52.dp),
                        shape = CircleShape,
                        color = HolocallColors.PrimaryBlue.copy(alpha = 0.18f),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            if (chat.isGroup) {
                                Icon(Icons.Default.Groups, null, tint = HolocallColors.PrimaryBlue)
                            } else {
                                Text(
                                    chat.peerName.take(1).uppercase(),
                                    color = HolocallColors.PrimaryBlue,
                                    style = MaterialTheme.typography.titleMedium,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = chat.peerName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = HolocallColors.TextPrimary,
                    maxLines = 1,
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = chatPreview(chat),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (chat.unreadCount > 0) HolocallColors.TextPrimary else HolocallColors.TextSecondary,
                    maxLines = 1,
                )
            }
            Spacer(Modifier.width(8.dp))
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                chat.lastMessageTime?.let { time ->
                    Text(formatChatTime(time), style = MaterialTheme.typography.labelSmall, color = HolocallColors.TextSecondary)
                }
                if (chat.unreadCount > 0) {
                    Surface(shape = CircleShape, color = HolocallColors.PrimaryBlue) {
                        Text(
                            chat.unreadCount.coerceAtMost(99).toString(),
                            color = Color.White,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        )
                    }
                }
            }
        }
        androidx.compose.material3.HorizontalDivider(
            modifier = Modifier.padding(start = 64.dp),
            color = HolocallColors.Divider.copy(alpha = 0.62f),
            thickness = 0.7.dp,
        )
    }
}

private fun chatPreview(chat: HomeChatRow): String = when (chat.lastMessageType) {
    "AUDIO" -> "Voice message"
    "LOCATION" -> "Shared a location"
    "IMAGE" -> "Photo"
    "FILE" -> "File"
    null -> "Tap to start chatting"
    else -> chat.lastMessageContent?.takeIf { it.isNotBlank() }?.let {
        if (chat.lastMessageMine) "You: $it" else it
    } ?: "Message"
}

private fun formatChatTime(iso: String): String = runCatching {
    val instant = runCatching { Instant.parse(iso) }.getOrElse { java.time.OffsetDateTime.parse(iso).toInstant() }
    val local = LocalDateTime.ofInstant(instant, ZoneId.systemDefault())
    val today = LocalDate.now()
    when {
        local.toLocalDate() == today -> local.format(DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.getDefault()))
        local.toLocalDate().isAfter(today.minusDays(7)) -> local.format(DateTimeFormatter.ofPattern("EEE", java.util.Locale.getDefault()))
        else -> local.format(DateTimeFormatter.ofPattern("dd/MM", java.util.Locale.getDefault()))
    }
}.getOrDefault("")

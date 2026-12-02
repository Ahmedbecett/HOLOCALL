@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.messages.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.lazy.LazyColumn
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
import com.holocall.messages.data.ConversationItem

/**
 * Messages Screen - List all conversations.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    selectedTab: String = com.holocall.design.components.NavTabs.MESSAGES,
    onNavigateTab: (String) -> Unit = {},
    onOpenConversation: (conversationId: String, peerId: String, peerName: String) -> Unit,
    onNewMessage: () -> Unit,
    viewModel: MessagesViewModel? = null,
) {
    val messagesState by viewModel?.messagesState?.collectAsState() ?: remember {
        mutableStateOf(MessagesState.Loading)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Messages", color = HolocallColors.TextPrimary) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
        bottomBar = {
            com.holocall.design.components.HolocallNavBar(
                selectedTab = selectedTab,
                onNavigateTab = onNavigateTab,
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNewMessage,
                containerColor = HolocallColors.PrimaryBlue,
            ) {
                Icon(Icons.Default.Edit, contentDescription = "New Message", tint = HolocallColors.TextPrimary)
            }
        },
    ) { paddingValues ->
        when (messagesState) {
            is MessagesState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                }
            }
            is MessagesState.Success -> {
                val conversations = (messagesState as MessagesState.Success).conversations
                if (conversations.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "No conversations yet",
                            color = HolocallColors.TextSecondary,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(paddingValues),
                        contentPadding = PaddingValues(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        var shownPinnedHeader = false
                        var shownAllHeader = false
                        conversations.forEach { conversation ->
                            if (conversation.pinned && !shownPinnedHeader) {
                                shownPinnedHeader = true
                                item(key = "header-pinned") {
                                    SectionLabel("PINNED")
                                }
                            }
                            if (!conversation.pinned && !shownAllHeader) {
                                shownAllHeader = true
                                item(key = "header-all") {
                                    if (shownPinnedHeader) SectionLabel("ALL CHATS")
                                }
                            }
                            item(key = conversation.id) {
                            var pinMenu by remember { mutableStateOf(false) }
                            Box {
                                ConversationListItem(
                                    conversation = conversation,
                                    onClick = { onOpenConversation(conversation.id, conversation.otherUserId, conversation.otherUserName) },
                                    onLongClick = { pinMenu = true },
                                )
                                DropdownMenu(expanded = pinMenu, onDismissRequest = { pinMenu = false }) {
                                    DropdownMenuItem(
                                        text = { Text(if (conversation.pinned) "Unpin" else "Pin to top") },
                                        onClick = {
                                            pinMenu = false
                                            viewModel?.setPinned(conversation.id, !conversation.pinned)
                                        },
                                    )
                                }
                            }
                            }
                        }
                    }
                }
            }
            is MessagesState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = (messagesState as MessagesState.Error).message,
                            color = HolocallColors.Error,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { viewModel?.loadConversations() }) { Text("Retry") }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ConversationListItem(
    conversation: ConversationItem,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(52.dp),
                shape = MaterialTheme.shapes.small,
                color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Person, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (conversation.pinned) {
                        Icon(
                            Icons.Default.PushPin,
                            contentDescription = "Pinned",
                            tint = HolocallColors.PrimaryBlue,
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                    }
                    Text(
                        text = conversation.otherUserName,
                        style = MaterialTheme.typography.bodyLarge,
                        color = HolocallColors.TextPrimary,
                    )
                }
                Text(
                    text = conversation.lastMessage ?: "",
                    style = MaterialTheme.typography.bodySmall,
                    color = HolocallColors.TextSecondary,
                    maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    text = formatChatTime(conversation.lastMessageTime),
                    color = HolocallColors.TextSecondary,
                    fontSize = 11.sp,
                )
                Spacer(modifier = Modifier.height(4.dp))
                if (conversation.unreadCount > 0) {
                    Badge(containerColor = HolocallColors.PrimaryBlue) {
                        Text(
                            text = "${conversation.unreadCount}",
                            color = HolocallColors.TextPrimary,
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
            }
        }
    }
}


private fun formatChatTime(iso: String?): String {
    if (iso.isNullOrBlank()) return ""
    return runCatching {
        val t = java.time.OffsetDateTime.parse(iso)
        val now = java.time.OffsetDateTime.now()
        val sameDay = t.toLocalDate() == now.toLocalDate()
        when {
            sameDay -> t.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
            t.toLocalDate() == now.minusDays(1).toLocalDate() -> "Yesterday"
            else -> t.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM"))
        }
    }.getOrDefault("")
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = HolocallColors.TextSecondary,
        modifier = Modifier.padding(start = 4.dp, top = 10.dp, bottom = 2.dp),
    )
}

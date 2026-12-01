@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.contacts.presentation

import androidx.compose.foundation.layout.*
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
import com.holocall.contacts.data.ContactItem
import com.holocall.design.theme.HolocallColors

/**
 * Contacts Screen - List all friends with search and add functionality.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContactsScreen(
    selectedTab: String = com.holocall.design.components.NavTabs.CONTACTS,
    onNavigateTab: (String) -> Unit = {},
    onStartCall: (contactId: String, callMode: String) -> Unit,
    onStartChat: (contactId: String) -> Unit,
    onAddFriend: () -> Unit,
    onFriendRequestClick: () -> Unit,
    onContactClick: (contactId: String) -> Unit,
    viewModel: ContactsViewModel? = null,
) {
    val contactsState by viewModel?.contactsState?.collectAsState() ?: remember {
        mutableStateOf(ContactsState.Loading)
    }

    var searchQuery by remember { mutableStateOf("") }
    // Call-mode chooser state (product spec: mode chosen per call).
    var pendingContactId by remember { mutableStateOf<String?>(null) }

    Scaffold(
        bottomBar = {
            com.holocall.design.components.HolocallNavBar(
                selectedTab = selectedTab,
                onNavigateTab = onNavigateTab,
            )
        },
        topBar = {
            TopAppBar(
                title = { Text("Contacts", color = HolocallColors.TextPrimary) },
                actions = {
                    IconButton(onClick = onFriendRequestClick) {
                        val pending by viewModel?.pendingRequests?.collectAsState() ?: remember { mutableStateOf(0) }
                        Badge(
                            containerColor = HolocallColors.PrimaryBlue,
                        ) {
                            Text(pending.toString())
                        }
                        Icon(
                            Icons.Default.PersonAdd,
                            contentDescription = "Friend Requests",
                            tint = HolocallColors.TextPrimary,
                        )
                    }
                    IconButton(onClick = onAddFriend) {
                        Icon(
                            Icons.Default.Add,
                            contentDescription = "Add Friend",
                            tint = HolocallColors.TextPrimary,
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues),
        ) {
            // Search bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                placeholder = { Text("Search contacts...") },
                leadingIcon = {
                    Icon(Icons.Default.Search, contentDescription = null)
                },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = HolocallColors.PrimaryBlue,
                    unfocusedBorderColor = HolocallColors.Divider,
                    cursorColor = HolocallColors.PrimaryBlue,
                ),
            )

            when (contactsState) {
                is ContactsState.Loading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                    }
                }

                is ContactsState.Error -> {
                    val error = (contactsState as ContactsState.Error).message
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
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
                        Button(onClick = { viewModel?.loadContacts() }) {
                            Text("Retry")
                        }
                    }
                }

                is ContactsState.Success -> {
                    val contacts = (contactsState as ContactsState.Success).contacts
                    if (contacts.isEmpty()) {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "No contacts yet. Add some friends!",
                                color = HolocallColors.TextSecondary,
                                style = MaterialTheme.typography.bodyLarge,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(contacts) { contact ->
                                ContactCard(
                                    contact = contact,
                                    onCallClick = { pendingContactId = contact.id },
                                    onMessageClick = { onStartChat(contact.id) },
                                    onContactClick = { onContactClick(contact.id) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Call-mode chooser (product spec) — Standard / 3D Human / AR per call.
    pendingContactId?.let { contactId ->
        com.holocall.design.components.CallModeChooserDialog(
            onDismiss = { pendingContactId = null },
            onSelect = { mode ->
                pendingContactId = null
                onStartCall(contactId, mode)
            },
        )
    }
}

@Composable
private fun ContactCard(
    contact: ContactItem,
    onCallClick: () -> Unit,
    onMessageClick: () -> Unit,
    onContactClick: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        onClick = onContactClick,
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

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = contact.displayName ?: contact.username,
                    style = MaterialTheme.typography.bodyLarge,
                    color = HolocallColors.TextPrimary,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        modifier = Modifier.size(8.dp),
                        shape = MaterialTheme.shapes.small,
                        color = if (contact.isOnline) HolocallColors.Success
                            else HolocallColors.TextSecondary,
                    ) {}
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (contact.isOnline) "Online" else "Offline",
                        style = MaterialTheme.typography.bodySmall,
                        color = HolocallColors.TextSecondary,
                    )
                }
            }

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

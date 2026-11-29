@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.home.presentation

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
import com.holocall.design.theme.HolocallColors
import com.holocall.home.data.ContactItem

/**
 * HOLOCALL Home Screen
 * Shows user's avatar, quick actions, and recent contacts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onNavigateToContacts: () -> Unit,
    onNavigateToCalls: () -> Unit,
    onNavigateToMessages: () -> Unit,
    onNavigateToProfile: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onNavigateToAvatarCreation: () -> Unit,
    onStartCall: (contactId: String, callMode: String) -> Unit,
    viewModel: HomeViewModel? = null,
) {
    val homeState by viewModel?.homeState?.collectAsState() ?: remember {
        mutableStateOf(HomeState.Loading)
    }
    // Call-mode chooser (product requirement): the caller picks Standard
    // Video / 3D Human / AR Presence per call — never forced.
    var pendingContactId by remember { mutableStateOf<String?>(null) }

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
            NavigationBar(
                containerColor = HolocallColors.SecondaryBackground,
            ) {
                NavigationBarItem(
                    selected = true,
                    onClick = {},
                    icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                    label = { Text("Home") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = HolocallColors.PrimaryBlue,
                        selectedTextColor = HolocallColors.PrimaryBlue,
                        unselectedIconColor = HolocallColors.TextSecondary,
                        unselectedTextColor = HolocallColors.TextSecondary,
                    ),
                )
                NavigationBarItem(
                    selected = false,
                    onClick = onNavigateToContacts,
                    icon = { Icon(Icons.Default.People, contentDescription = "Contacts") },
                    label = { Text("Contacts") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = HolocallColors.PrimaryBlue,
                        selectedTextColor = HolocallColors.PrimaryBlue,
                        unselectedIconColor = HolocallColors.TextSecondary,
                        unselectedTextColor = HolocallColors.TextSecondary,
                    ),
                )
                NavigationBarItem(
                    selected = false,
                    onClick = onNavigateToCalls,
                    icon = { Icon(Icons.Default.Phone, contentDescription = "Calls") },
                    label = { Text("Calls") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = HolocallColors.PrimaryBlue,
                        selectedTextColor = HolocallColors.PrimaryBlue,
                        unselectedIconColor = HolocallColors.TextSecondary,
                        unselectedTextColor = HolocallColors.TextSecondary,
                    ),
                )
                NavigationBarItem(
                    selected = false,
                    onClick = onNavigateToMessages,
                    icon = { Icon(Icons.Default.Message, contentDescription = "Messages") },
                    label = { Text("Messages") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = HolocallColors.PrimaryBlue,
                        selectedTextColor = HolocallColors.PrimaryBlue,
                        unselectedIconColor = HolocallColors.TextSecondary,
                        unselectedTextColor = HolocallColors.TextSecondary,
                    ),
                )
                NavigationBarItem(
                    selected = false,
                    onClick = onNavigateToProfile,
                    icon = { Icon(Icons.Default.Person, contentDescription = "Profile") },
                    label = { Text("Profile") },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = HolocallColors.PrimaryBlue,
                        selectedTextColor = HolocallColors.PrimaryBlue,
                        unselectedIconColor = HolocallColors.TextSecondary,
                        unselectedTextColor = HolocallColors.TextSecondary,
                    ),
                )
            }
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
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues)
                        .padding(horizontal = 16.dp),
                ) {
                    // User Avatar Card
                    item {
                        Spacer(modifier = Modifier.height(16.dp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(
                                containerColor = HolocallColors.SurfaceCard,
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                // Avatar Preview (placeholder for 3D avatar)
                                Surface(
                                    modifier = Modifier.size(120.dp),
                                    shape = MaterialTheme.shapes.medium,
                                    color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            Icons.Default.Person,
                                            contentDescription = "Your Avatar",
                                            modifier = Modifier.size(60.dp),
                                            tint = HolocallColors.PrimaryBlue,
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = data.displayName ?: data.username,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = HolocallColors.TextPrimary,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                TextButton(onClick = onNavigateToAvatarCreation) {
                                    Text("Customize Avatar", color = HolocallColors.PrimaryBlue)
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    // Recent Contacts
                    item {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Recent Contacts",
                                style = MaterialTheme.typography.titleMedium,
                                color = HolocallColors.TextPrimary,
                            )
                            TextButton(onClick = onNavigateToContacts) {
                                Text("See All", color = HolocallColors.PrimaryBlue)
                            }
                        }
                        Spacer(modifier = Modifier.height(8.dp))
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

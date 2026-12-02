@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.calls.presentation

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
import com.holocall.calls.data.CallHistoryItem
import com.holocall.design.theme.HolocallColors
import com.holocall.common.util.toIsoDate
import com.holocall.common.util.toRelativeTimeString

/**
 * Calls History Screen - Shows all recent calls.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CallsScreen(
    selectedTab: String = com.holocall.design.components.NavTabs.CALLS,
    onNavigateTab: (String) -> Unit = {},
    onCallContact: (contactId: String, callMode: String) -> Unit,
    onNavigateToContacts: () -> Unit,
    viewModel: CallsViewModel? = null,
) {
    val callsState by viewModel?.callsState?.collectAsState() ?: remember {
        mutableStateOf(CallsState.Loading)
    }
    val currentUserId by viewModel?.currentUserId?.collectAsState() ?: remember {
        mutableStateOf<String?>(null)
    }

    // Call-mode chooser state — tapping the call icon on a history entry
    // offers Standard / 3D Human / AR per the product spec.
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
                title = { Text("Call History", color = HolocallColors.TextPrimary) },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
        floatingActionButton = {
            FloatingActionButton(
                onClick = onNavigateToContacts,
                containerColor = HolocallColors.PrimaryBlue,
            ) {
                Icon(Icons.Default.Phone, contentDescription = "New Call", tint = HolocallColors.TextPrimary)
            }
        },
    ) { paddingValues ->
        when (callsState) {
            is CallsState.Loading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                }
            }
            is CallsState.Success -> {
                val calls = (callsState as CallsState.Success).calls
                val roomsVm = viewModel
                val roomsState by roomsVm?.roomsState?.collectAsState()
                    ?: remember { mutableStateOf(CallsViewModel.RoomsState.Loading) }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // ===== Stage E: HOLO Rooms =====
                    item(key = "rooms-header") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "HOLO Rooms",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = HolocallColors.TextPrimary,
                                )
                                Text(
                                    "Group voice rooms — live now",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HolocallColors.TextSecondary,
                                )
                            }
                            var showCreate by remember { mutableStateOf(false) }
                            Button(onClick = { showCreate = true }) { Text("New room") }
                            if (showCreate) {
                                var name by remember { mutableStateOf("") }
                                androidx.compose.material3.AlertDialog(
                                    onDismissRequest = { showCreate = false },
                                    confirmButton = {
                                        TextButton(onClick = {
                                            showCreate = false
                                            if (name.isNotBlank()) roomsVm?.createRoom(name.trim(), null)
                                        }) { Text("Create") }
                                    },
                                    dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } },
                                    title = { Text("New HOLO Room") },
                                    text = {
                                        OutlinedTextField(
                                            value = name,
                                            onValueChange = { name = it },
                                            placeholder = { Text("Room name") },
                                            singleLine = true,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    when (roomsState) {
                        is CallsViewModel.RoomsState.Success -> {
                            val rooms = (roomsState as CallsViewModel.RoomsState.Success).rooms
                            if (rooms.isEmpty()) {
                                item(key = "rooms-empty") {
                                    Text(
                                        "No active rooms — create one and share it with friends",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = HolocallColors.TextSecondary,
                                    )
                                }
                            }
                            items(rooms, key = { "room-${it.id}" }) { room ->
                                val ctx = androidx.compose.ui.platform.LocalContext.current
                                RoomCard(
                                    room = room,
                                    myUserId = currentUserId,
                                    onJoin = {
                                        val ctx = ctx
                                        roomsVm?.joinRoom(room.id) { roomId, info ->
                                            val (nm, role) = info.split('|').let { it.getOrNull(0) to it.getOrNull(1) }
                                            android.widget.Toast.makeText(
                                                ctx,
                                                "Joined $nm as $role",
                                                android.widget.Toast.LENGTH_SHORT,
                                            ).show()
                                        }
                                    },
                                    onEnd = { roomsVm?.endRoom(room.id) },
                                )
                            }
                        }
                        else -> {}
                    }

                    // ===== Call history =====
                    if (calls.isEmpty()) {
                        item(key = "calls-empty") {
                            Text(
                                "No calls yet",
                                color = HolocallColors.TextSecondary,
                                style = MaterialTheme.typography.bodyLarge,
                                modifier = Modifier.padding(top = 12.dp),
                            )
                        }
                    }
                    items(calls, key = { "call-${it.id}" }) { call ->
                        CallHistoryCard(
                            call = call,
                            onCallClick = { pendingContactId = call.contactId },
                        )
                    }
                }
            }
            is CallsState.Error -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(paddingValues),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = (callsState as CallsState.Error).message,
                            color = HolocallColors.Error,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(onClick = { viewModel?.loadCalls() }) {
                            Text("Retry")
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
                onCallContact(contactId, mode)
            },
        )
    }
}

@Composable
private fun CallHistoryCard(
    call: CallHistoryItem,
    onCallClick: () -> Unit,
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
                    Icon(Icons.Default.Person, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = call.contactName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = HolocallColors.TextPrimary,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // Call direction icon
                    val (icon, color) = when (call.direction) {
                        "incoming" -> Icons.Default.CallReceived to HolocallColors.Success
                        "outgoing" -> Icons.Default.CallMade to HolocallColors.PrimaryBlue
                        "missed" -> Icons.Default.CallMissed to HolocallColors.Error
                        else -> Icons.Default.Call to HolocallColors.TextSecondary
                    }
                    Icon(
                        icon,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = color,
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = call.timestamp.toIsoDate()?.toRelativeTimeString() ?: call.timestamp,
                        style = MaterialTheme.typography.bodySmall,
                        color = HolocallColors.TextSecondary,
                    )
                }
            }

            if (call.duration != null) {
                Text(
                    text = call.duration,
                    style = MaterialTheme.typography.bodySmall,
                    color = HolocallColors.TextSecondary,
                )
            }

            if (call.direction != "unknown") {
                IconButton(onClick = onCallClick) {
                    Icon(
                        Icons.Default.Phone,
                        contentDescription = "Call again",
                        tint = HolocallColors.PrimaryBlue,
                    )
                }
            }
        }
    }
}


@Composable
private fun RoomCard(
    room: com.holocall.network.data.model.RoomResponse,
    myUserId: String?,
    onJoin: () -> Unit,
    onEnd: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                modifier = Modifier.size(48.dp),
                shape = MaterialTheme.shapes.small,
                color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.Groups, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(room.name, style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary)
                Text(
                    "${room.participantCount} in room · host ${room.host?.displayName ?: room.host?.username ?: "—"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = HolocallColors.TextSecondary,
                )
            }
            Button(onClick = onJoin, contentPadding = PaddingValues(horizontal = 14.dp)) {
                Text("Join")
            }
            if (room.hostId == myUserId) {
                TextButton(onClick = onEnd) { Text("End", color = HolocallColors.Error) }
            }
        }
    }
}

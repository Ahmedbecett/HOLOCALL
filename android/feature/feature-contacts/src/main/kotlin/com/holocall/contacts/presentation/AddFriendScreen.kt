@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.contacts.presentation

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.holocall.design.theme.HolocallColors
import com.holocall.network.BuildConfig

/**
 * Add Friend — search ALL HOLOCALL users by name or @username and send
 * friend requests (Messenger-style people search).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddFriendScreen(
    onBack: () -> Unit,
    viewModel: AddFriendViewModel? = null,
) {
    val vm = viewModel ?: return
    val state by vm.state.collectAsState()
    val authHeader by vm.authHeader.collectAsState()
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add Friend", color = HolocallColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
    ) { pad ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(pad)
                .padding(horizontal = 16.dp),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = { vm.onQueryChanged(it) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search by name or @username…") },
                leadingIcon = { Icon(Icons.Default.Search, null, tint = HolocallColors.PrimaryBlue) },
                trailingIcon = {
                    if (state.searching) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = HolocallColors.PrimaryBlue,
                        )
                    } else if (state.query.isNotEmpty()) {
                        IconButton(onClick = { vm.onQueryChanged("") }) {
                            Icon(Icons.Default.Close, "Clear", tint = HolocallColors.TextSecondary)
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = HolocallColors.PrimaryBlue,
                    unfocusedBorderColor = HolocallColors.Divider,
                ),
            )

            Spacer(Modifier.height(8.dp))

            state.error?.let { err ->
                Text(err, color = HolocallColors.Error, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
            }

            // Accept feedback ("X is now your friend ✓") — auto-clears
            state.handledMessage?.let { msg ->
                Text(msg, color = HolocallColors.Success, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                androidx.compose.runtime.LaunchedEffect(msg) {
                    kotlinx.coroutines.delay(2500)
                    vm.clearHandledMessage()
                }
            }

            if (state.query.trim().length < 2) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.PersonSearch,
                            null,
                            modifier = Modifier.size(56.dp),
                            tint = HolocallColors.TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "Type at least 2 letters to find people on HOLOCALL",
                            color = HolocallColors.TextSecondary,
                            fontSize = 14.sp,
                        )
                    }
                }
            } else if (state.searched && state.results.isEmpty() && !state.searching) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.PersonOff,
                            null,
                            modifier = Modifier.size(56.dp),
                            tint = HolocallColors.TextSecondary,
                        )
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "No accounts found for \"${state.query.trim()}\"",
                            color = HolocallColors.TextSecondary,
                            fontSize = 14.sp,
                        )
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 16.dp),
                ) {
                    items(state.results, key = { it.id }) { user ->
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = HolocallColors.SurfaceCard,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                // Avatar (profile photo via /media with JWT, or initial)
                                val mediaUrl = user.profileImageKey?.takeIf { it.startsWith("db:") }
                                    ?.let { "${BuildConfig.API_BASE_URL}media/${it.removePrefix("db:")}" }
                                if (mediaUrl != null) {
                                    coil.compose.AsyncImage(
                                        model = coil.request.ImageRequest.Builder(context)
                                            .data(mediaUrl)
                                            .addHeader("Authorization", authHeader)
                                            .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                                            .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(46.dp).clip(CircleShape),
                                    )
                                } else {
                                    Surface(
                                        shape = CircleShape,
                                        color = HolocallColors.PrimaryBlue.copy(alpha = 0.25f),
                                    ) {
                                        Box(Modifier.size(46.dp), contentAlignment = Alignment.Center) {
                                            Text(
                                                (user.displayName ?: user.username).take(1).uppercase(),
                                                color = HolocallColors.PrimaryBlue,
                                                fontSize = 18.sp,
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        user.displayName ?: user.username,
                                        color = HolocallColors.TextPrimary,
                                        fontSize = 15.sp,
                                    )
                                    Text(
                                        "@${user.username}",
                                        color = HolocallColors.TextSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                                when (user.friendshipStatus) {
                                    "FRIENDS" -> {
                                        Icon(
                                            Icons.Default.CheckCircle,
                                            "Friends",
                                            tint = HolocallColors.Success,
                                        )
                                    }
                                    "PENDING_SENT", "PENDING_RECEIVED" -> {
                                        Text(
                                            "Pending",
                                            color = HolocallColors.TextSecondary,
                                            fontSize = 13.sp,
                                        )
                                    }
                                    else -> {
                                        Button(
                                            onClick = { vm.sendFriendRequest(user.id) },
                                            enabled = user.id !in state.addingIds,
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = HolocallColors.PrimaryBlue,
                                            ),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        ) {
                                            if (user.id in state.addingIds) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 2.dp,
                                                    color = HolocallColors.TextPrimary,
                                                )
                                            } else if (user.id in state.addedIds) {
                                                Text("Sent ✓")
                                            } else {
                                                Icon(Icons.Default.PersonAdd, null, Modifier.size(16.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Add")
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

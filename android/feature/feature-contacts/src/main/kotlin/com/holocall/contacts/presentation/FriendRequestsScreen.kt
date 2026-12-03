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
 * Incoming friend requests — Accept / Reject (Messenger-style).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FriendRequestsScreen(
    onBack: () -> Unit,
    viewModel: FriendRequestsViewModel? = null,
) {
    val vm = viewModel ?: return
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    val authHeader by vm.authHeader.collectAsState()

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.handledMessage) {
        state.handledMessage?.let {
            snackbar.showSnackbar(it)
            vm.clearMessage()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            TopAppBar(
                title = { Text("Friend Requests", color = HolocallColors.TextPrimary) },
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
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                state.loading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                    }
                }
                state.error != null && state.requests.isEmpty() -> {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(state.error ?: "", color = HolocallColors.Error, fontSize = 14.sp)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { vm.load() }, colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue)) {
                            Text("Retry")
                        }
                    }
                }
                state.requests.isEmpty() && state.sentRequests.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                Icons.Default.NotificationsNone,
                                null,
                                modifier = Modifier.size(56.dp),
                                tint = HolocallColors.TextSecondary,
                            )
                            Spacer(Modifier.height(12.dp))
                            Text(
                                "لا توجد طلبات صداقة جديدة\nNo pending friend requests",
                                color = HolocallColors.TextSecondary,
                                fontSize = 14.sp,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 12.dp),
                    ) {
                        if (state.requests.isNotEmpty()) {
                            item(key = "incoming-header") {
                                Text(
                                    "Incoming Request",
                                    color = HolocallColors.PrimaryBlue,
                                    fontSize = 13.sp,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                        }
                        items(state.requests, key = { it.id }) { req ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = HolocallColors.SurfaceCard,
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    val mediaUrl = req.profileImageKey?.takeIf { it.startsWith("db:") }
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
                                            modifier = Modifier.size(48.dp).clip(CircleShape),
                                        )
                                    } else {
                                        Surface(shape = CircleShape, color = HolocallColors.PrimaryBlue.copy(alpha = 0.25f)) {
                                            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                                Text(
                                                    req.name.take(1).uppercase(),
                                                    color = HolocallColors.PrimaryBlue,
                                                    fontSize = 18.sp,
                                                )
                                            }
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(req.name, color = HolocallColors.TextPrimary, fontSize = 15.sp)
                                        Text("@${req.username}", color = HolocallColors.TextSecondary, fontSize = 12.sp)
                                    }
                                    if (req.id in state.busyIds) {
                                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = HolocallColors.PrimaryBlue)
                                    } else {
                                        Button(
                                            onClick = { vm.accept(req) },
                                            colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                        ) {
                                            Icon(Icons.Default.Check, null, Modifier.size(16.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Accept")
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        OutlinedButton(
                                            onClick = { vm.reject(req) },
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                        ) {
                                            Text("Reject", color = HolocallColors.Error)
                                        }
                                    }
                                }
                            }
                        }

                        // ===== Outgoing: "Request Sent" (no action available) =====
                        if (state.sentRequests.isNotEmpty()) {
                            item(key = "sent-header") {
                                Text(
                                    "Request Sent",
                                    color = HolocallColors.TextSecondary,
                                    fontSize = 13.sp,
                                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                    modifier = Modifier.padding(top = 8.dp),
                                )
                            }
                            items(state.sentRequests, key = { "sent-" + it.id }) { sent ->
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = HolocallColors.SurfaceCard.copy(alpha = 0.6f),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        val mediaUrl = sent.profileImageKey?.takeIf { it.startsWith("db:") }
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
                                                modifier = Modifier.size(48.dp).clip(CircleShape),
                                            )
                                        } else {
                                            Surface(shape = CircleShape, color = HolocallColors.PrimaryBlue.copy(alpha = 0.25f)) {
                                                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                                    Text(
                                                        sent.name.take(1).uppercase(),
                                                        color = HolocallColors.PrimaryBlue,
                                                        fontSize = 18.sp,
                                                    )
                                                }
                                            }
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(sent.name, color = HolocallColors.TextPrimary, fontSize = 15.sp)
                                            Text("@${sent.username}", color = HolocallColors.TextSecondary, fontSize = 12.sp)
                                        }
                                        Text(
                                            "Request Sent",
                                            color = HolocallColors.TextSecondary,
                                            fontSize = 13.sp,
                                        )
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

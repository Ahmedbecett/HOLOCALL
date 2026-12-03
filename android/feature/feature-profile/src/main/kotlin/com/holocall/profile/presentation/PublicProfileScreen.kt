@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.profile.presentation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Report
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.request.ImageRequest
import com.holocall.design.theme.HolocallColors
import com.holocall.network.BuildConfig
import com.holocall.profile.R

@Composable
fun PublicProfileScreen(
    userId: String,
    onBack: () -> Unit,
    onMessage: (userId: String, name: String) -> Unit,
    onStartCall: (userId: String, name: String, mode: String) -> Unit,
    viewModel: PublicProfileViewModel,
) {
    val state by viewModel.state.collectAsState()
    val authHeader by viewModel.authHeader.collectAsState()
    var menuExpanded by remember { mutableStateOf(false) }
    var confirmBlock by remember { mutableStateOf(false) }
    var confirmReport by remember { mutableStateOf(false) }

    LaunchedEffect(userId) { viewModel.load(userId) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile", color = HolocallColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                actions = {
                    if (state is PublicProfileState.Success) {
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Profile actions", tint = HolocallColors.TextSecondary)
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                DropdownMenuItem(
                                    text = { Text("Report profile") },
                                    leadingIcon = { Icon(Icons.Default.Report, null) },
                                    onClick = { menuExpanded = false; confirmReport = true },
                                )
                                DropdownMenuItem(
                                    text = { Text("Block user") },
                                    leadingIcon = { Icon(Icons.Default.Block, null) },
                                    onClick = { menuExpanded = false; confirmBlock = true },
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = HolocallColors.PrimaryBackground),
            )
        },
        containerColor = HolocallColors.PrimaryBackground,
    ) { padding ->
        when (val current = state) {
            PublicProfileState.Loading -> Box(
                Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
            }
            is PublicProfileState.Error -> Column(
                Modifier.fillMaxSize().padding(padding).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(current.message, color = HolocallColors.TextSecondary, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = { viewModel.load(userId) }) { Text("Retry") }
            }
            is PublicProfileState.Success -> {
                val profile = current.profile
                val displayName = profile.displayName?.takeIf { it.isNotBlank() } ?: profile.username
                val context = LocalContext.current
                val mediaId = profile.profileImageKey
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
                            .size(360, 360)
                            .build()
                    }
                }

                Column(
                    Modifier.fillMaxSize().padding(padding),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(22.dp))
                    Box(contentAlignment = Alignment.Center) {
                        Surface(
                            modifier = Modifier.size(154.dp),
                            shape = CircleShape,
                            color = HolocallColors.SurfaceCard,
                            border = BorderStroke(
                                2.dp,
                                Brush.linearGradient(listOf(HolocallColors.PrimaryBlue, HolocallColors.PrimaryPurple)),
                            ),
                        ) {
                            if (imageRequest != null) {
                                coil.compose.AsyncImage(
                                    model = imageRequest,
                                    contentDescription = "$displayName profile photo",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().padding(4.dp).clip(CircleShape),
                                )
                            } else {
                                androidx.compose.foundation.Image(
                                    painter = painterResource(R.drawable.holo_presence_art),
                                    contentDescription = "Holographic presence avatar",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().padding(4.dp).clip(CircleShape),
                                )
                            }
                        }
                        if (profile.isOnline) {
                            Surface(
                                modifier = Modifier.align(Alignment.BottomEnd).size(22.dp),
                                shape = CircleShape,
                                color = HolocallColors.Success,
                                border = BorderStroke(3.dp, HolocallColors.PrimaryBackground),
                            ) {}
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(displayName, style = MaterialTheme.typography.headlineSmall, color = HolocallColors.TextPrimary, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(3.dp))
                    Text("@${profile.username}", color = HolocallColors.TextSecondary, fontSize = 14.sp)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        StatusPill(if (profile.isFriend) "Friend" else "Public profile", HolocallColors.PrimaryBlue)
                        StatusPill(if (profile.isOnline) "Online" else "Offline", if (profile.isOnline) HolocallColors.Success else HolocallColors.TextSecondary)
                    }
                    profile.bio?.takeIf { it.isNotBlank() }?.let { bio ->
                        Text(
                            bio,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 30.dp, vertical = 18.dp),
                            color = HolocallColors.TextSecondary,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                        )
                    }
                    Spacer(Modifier.height(20.dp))
                    if (profile.isFriend && !profile.blocked) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 22.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Button(
                                onClick = { onMessage(profile.userId, displayName) },
                                enabled = !current.busy,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
                                shape = RoundedCornerShape(24.dp),
                            ) { Text("Message") }
                            OutlinedButton(
                                onClick = { onStartCall(profile.userId, displayName, "AUDIO") },
                                enabled = !current.busy,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(24.dp),
                            ) {
                                Icon(Icons.Default.Call, null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Call")
                            }
                        }
                        Button(
                            onClick = { onStartCall(profile.userId, displayName, "HOLOGRAM") },
                            enabled = !current.busy,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 22.dp, vertical = 8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryPurple),
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            Icon(Icons.Default.VideoCall, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(7.dp))
                            Text("Start 3D video call")
                        }
                    } else if (!profile.blocked) {
                        Button(
                            onClick = { viewModel.sendFriendRequest() },
                            enabled = !current.busy && !profile.friendRequestSent,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = HolocallColors.PrimaryBlue),
                            shape = RoundedCornerShape(24.dp),
                        ) {
                            if (current.busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            else Icon(Icons.Default.PersonAdd, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(8.dp))
                            Text(if (profile.friendRequestSent) "Request sent" else "Add friend")
                        }
                    }
                    if (profile.avatarStatus != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 18.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = HolocallColors.SurfaceCard,
                            border = BorderStroke(1.dp, HolocallColors.Divider),
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Default.VideoCall, null, tint = HolocallColors.PrimaryBlue)
                                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                    Text("3D presence", color = HolocallColors.TextPrimary, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        if (profile.avatarStatus == "COMPLETED") "Ready for a hologram call" else "Avatar ${profile.avatarStatus.lowercase()}",
                                        color = HolocallColors.TextSecondary,
                                        fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                    current.actionMessage?.let { message ->
                        Surface(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp).clickable { viewModel.dismissActionMessage() },
                            shape = RoundedCornerShape(12.dp),
                            color = HolocallColors.SurfaceCard,
                        ) {
                            Text(message, modifier = Modifier.padding(12.dp), color = HolocallColors.TextSecondary, textAlign = TextAlign.Center)
                        }
                    }
                    if (profile.blocked) {
                        Text("You blocked this user.", color = HolocallColors.TextSecondary, modifier = Modifier.padding(16.dp))
                    }
                }

                if (confirmBlock) {
                    AlertDialog(
                        onDismissRequest = { confirmBlock = false },
                        title = { Text("Block $displayName?") },
                        text = { Text("They won't be able to contact you, and their private profile details will be hidden.") },
                        confirmButton = {
                            TextButton(
                                enabled = !current.busy,
                                onClick = { confirmBlock = false; viewModel.blockUser() },
                            ) { Text("Block", color = HolocallColors.Error) }
                        },
                        dismissButton = { TextButton(onClick = { confirmBlock = false }) { Text("Cancel") } },
                        containerColor = HolocallColors.SurfaceCard,
                    )
                }
                if (confirmReport) {
                    AlertDialog(
                        onDismissRequest = { confirmReport = false },
                        title = { Text("Report $displayName?") },
                        text = { Text("A report will be sent to the moderation team for review.") },
                        confirmButton = {
                            TextButton(
                                enabled = !current.busy,
                                onClick = { confirmReport = false; viewModel.reportUser() },
                            ) { Text("Report", color = HolocallColors.Error) }
                        },
                        dismissButton = { TextButton(onClick = { confirmReport = false }) { Text("Cancel") } },
                        containerColor = HolocallColors.SurfaceCard,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Surface(shape = CircleShape, color = color.copy(alpha = 0.15f)) {
        Text(
            label,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            color = color,
            fontSize = 11.sp,
        )
    }
}

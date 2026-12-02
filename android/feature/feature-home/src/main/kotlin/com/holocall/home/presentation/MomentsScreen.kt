@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.home.presentation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.holocall.design.theme.HolocallColors
import com.holocall.network.BuildConfig

/**
 * HOLO MOMENTS — 24h stories from the user and accepted friends, all real
 * backend data. Photo moments render through the JWT-guarded /media endpoint.
 */
@Composable
fun MomentsScreen(
    onBack: () -> Unit,
    onReplyToUser: (userId: String, username: String) -> Unit,
    viewModel: MomentsViewModel? = null,
) {
    val vm = viewModel ?: return
    val state by vm.state.collectAsState()
    val authHeader by vm.authHeader.collectAsState()
    val context = LocalContext.current

    val imagePicker = rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent(),
    ) { uri -> if (uri != null) vm.createImageMoment(uri) }

    var showComposer by remember { mutableStateOf(false) }
    var composerText by remember { mutableStateOf("") }

    Scaffold(
        containerColor = HolocallColors.PrimaryBackground,
        topBar = {
            TopAppBar(
                title = { Text("Moments", color = HolocallColors.TextPrimary) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = HolocallColors.TextPrimary)
                    }
                },
                actions = {
                    IconButton(onClick = { imagePicker.launch("image/*") }) {
                        Icon(Icons.Default.AddAPhoto, "Photo moment", tint = HolocallColors.PrimaryBlue)
                    }
                    IconButton(onClick = { showComposer = true }) {
                        Icon(Icons.Default.Edit, "Text moment", tint = HolocallColors.PrimaryBlue)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = HolocallColors.PrimaryBackground,
                ),
            )
        },
    ) { padding ->
        if (state.loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
            }
            return@Scaffold
        }
        Column(Modifier.padding(padding)) {
            state.error?.let {
                Text(
                    it,
                    color = HolocallColors.Error,
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    textAlign = TextAlign.Center,
                )
            }
            if (state.moments.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            Icons.Default.FavoriteBorder,
                            null,
                            tint = HolocallColors.TextSecondary,
                            modifier = Modifier.size(48.dp),
                        )
                        Spacer(Modifier.height(12.dp))
                        Text("No moments yet — share one!", color = HolocallColors.TextSecondary)
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(state.moments, key = { it.id }) { moment ->
                        MomentCard(
                            moment = moment,
                            authHeader = authHeader,
                            onView = { vm.markViewed(moment) },
                            onReply = { onReplyToUser(moment.userId, moment.user?.username ?: "") },
                            onDelete = { if (moment.mine) vm.delete(moment) },
                        )
                    }
                }
            }
        }
    }

    if (showComposer) {
        AlertDialog(
            onDismissRequest = { showComposer = false },
            confirmButton = {
                TextButton(onClick = {
                    vm.createTextMoment(composerText)
                    composerText = ""
                    showComposer = false
                }) { Text("Share", color = HolocallColors.PrimaryBlue) }
            },
            dismissButton = {
                TextButton(onClick = { showComposer = false }) {
                    Text("Cancel", color = HolocallColors.TextSecondary)
                }
            },
            title = { Text("New moment", color = HolocallColors.TextPrimary) },
            text = {
                OutlinedTextField(
                    value = composerText,
                    onValueChange = { composerText = it },
                    placeholder = { Text("What's on your mind?", color = HolocallColors.TextSecondary) },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 3,
                )
            },
        )
    }

    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot { }
    }
}

@Composable
private fun MomentCard(
    moment: com.holocall.network.data.model.MomentResponse,
    authHeader: String,
    onView: () -> Unit,
    onReply: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
        modifier = Modifier.fillMaxWidth().clickable { onView() },
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val photoUrl = moment.user?.profile?.profileImageKey
                    ?.takeIf { it.startsWith("db:") }
                    ?.let { "${BuildConfig.API_BASE_URL}media/${it.removePrefix("db:")}" }
                if (photoUrl != null) {
                    coil.compose.AsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current)
                            .data(photoUrl)
                            .addHeader("Authorization", authHeader)
                            .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                            .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(40.dp).clip(CircleShape),
                    )
                } else {
                    Surface(shape = CircleShape, color = HolocallColors.PrimaryBlue.copy(alpha = 0.25f)) {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            Text(
                                (moment.user?.displayName ?: moment.user?.username ?: "?").take(1).uppercase(),
                                color = HolocallColors.PrimaryBlue,
                            )
                        }
                    }
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        moment.user?.displayName ?: moment.user?.username ?: "Unknown",
                        color = HolocallColors.TextPrimary,
                    )
                    Text(
                        formatMomentTime(moment.createdAt) + if (moment.mine) " · You" else "",
                        color = HolocallColors.TextSecondary,
                        fontSize = 12.sp,
                    )
                }
                if (moment.mine) {
                    Text(
                        "${moment.viewersCount} views",
                        color = HolocallColors.PrimaryBlue,
                        fontSize = 12.sp,
                    )
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Default.Delete, "Delete", tint = HolocallColors.TextSecondary)
                    }
                } else if (moment.viewedByMe) {
                    Text("Seen", color = HolocallColors.TextSecondary, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(8.dp))
            val mediaUrl = moment.mediaId?.let { "${BuildConfig.API_BASE_URL}media/$it" }
            if (moment.kind == "IMAGE" && mediaUrl != null) {
                coil.compose.AsyncImage(
                    model = coil.request.ImageRequest.Builder(LocalContext.current)
                        .data(mediaUrl)
                        .addHeader("Authorization", authHeader)
                        .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                        .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                        .build(),
                    contentDescription = "Moment photo",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .clip(RoundedCornerShape(12.dp)),
                )
            }
            moment.text?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, color = HolocallColors.TextPrimary)
            }
            if (!moment.mine) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = onReply) {
                        Text("Reply", color = HolocallColors.PrimaryBlue)
                    }
                }
            }
        }
    }
}

private fun formatMomentTime(iso: String): String = runCatching {
    val instant = java.time.Instant.parse(iso)
    val local = java.time.LocalDateTime.ofInstant(instant, java.time.ZoneId.systemDefault())
    val mins = java.time.Duration.between(local, java.time.LocalDateTime.now()).toMinutes()
    when {
        mins < 1 -> "just now"
        mins < 60 -> "${mins}m ago"
        mins < 1440 -> "${mins / 60}h ago"
        else -> local.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM"))
    }
}.getOrDefault("")

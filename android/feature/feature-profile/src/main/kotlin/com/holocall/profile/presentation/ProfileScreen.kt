@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.holocall.profile.presentation

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.holocall.design.theme.HolocallColors
import com.holocall.network.BuildConfig
import com.holocall.profile.R

/**
 * Profile Screen - Shows user's profile, avatar, and actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen(
    selectedTab: String = com.holocall.design.components.NavTabs.PROFILE,
    onNavigateTab: (String) -> Unit = {},
    onNavigateToContacts: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onOpenAvatar: () -> Unit = {},
    onLogout: () -> Unit,
    viewModel: ProfileViewModel? = null,
) {
    val profileState by viewModel?.profileState?.collectAsState() ?: remember {
        mutableStateOf(ProfileState.Loading)
    }
    val editState by viewModel?.editState?.collectAsState() ?: remember {
        mutableStateOf(EditProfileState())
    }
    val authHeader by viewModel?.authHeader?.collectAsState() ?: remember {
        mutableStateOf("")
    }

    val context = LocalContext.current
    var showEditDialog by remember { mutableStateOf(false) }
    var pickedImageUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var bioInput by remember { mutableStateOf("") }

    val photoPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri -> if (uri != null) pickedImageUri = uri }

    // Close the dialog when the save completes
    LaunchedEffect(editState.done) {
        if (editState.done) {
            showEditDialog = false
            pickedImageUri = null
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Profile", color = HolocallColors.TextPrimary) },
                actions = {
                    IconButton(onClick = onNavigateToSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "Settings", tint = HolocallColors.TextPrimary)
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
            )
        },
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(modifier = Modifier.height(24.dp))

            when (profileState) {
                is ProfileState.Loading -> {
                    CircularProgressIndicator(color = HolocallColors.PrimaryBlue)
                }

                is ProfileState.Success -> {
                    val profile = (profileState as ProfileState.Success).data

                    // Profile photo (uploaded via POST /media, streamed via GET /media/:id
                    // with the JWT header) — tap to choose a new photo from the phone.
                    Box(contentAlignment = Alignment.Center) {
                        val imgKey = (profileState as? ProfileState.Success)?.data?.profileImageKey
                        val mediaUrl = imgKey?.takeIf { it.startsWith("db:") }
                            ?.let { "${BuildConfig.API_BASE_URL}media/${it.removePrefix("db:")}" }
                        if (mediaUrl != null) {
                            AsyncImage(
                                model = coil.request.ImageRequest.Builder(context)
                                    .data(mediaUrl)
                                    .addHeader("Authorization", authHeader)
                                    .memoryCachePolicy(coil.request.CachePolicy.DISABLED)
                                    .diskCachePolicy(coil.request.CachePolicy.DISABLED)
                                    .build(),
                                contentDescription = "Profile photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(110.dp)
                                    .clip(CircleShape)
                                    .clickable { photoPicker.launch("image/*") },
                            )
                        } else {
                            Surface(
                                modifier = Modifier
                                    .size(100.dp)
                                    .clickable { photoPicker.launch("image/*") },
                                shape = CircleShape,
                                color = HolocallColors.PrimaryBlue.copy(alpha = 0.2f),
                            ) {
                                androidx.compose.foundation.Image(
                                    painter = painterResource(R.drawable.holo_presence_art),
                                    contentDescription = "Holographic presence avatar",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize().clip(CircleShape),
                                )
                            }
                        }
                        // Small camera badge
                        Surface(
                            shape = CircleShape,
                            color = HolocallColors.PrimaryBlue,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .size(30.dp)
                                .clickable { photoPicker.launch("image/*") },
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    Icons.Default.CameraAlt,
                                    contentDescription = "Change photo",
                                    tint = HolocallColors.TextPrimary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                    if (pickedImageUri != null) {
                        Text(
                            "Photo selected — open Edit Profile to save",
                            fontSize = 12.sp,
                            color = HolocallColors.Success,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    // Name
                    Text(
                        text = profile.displayName ?: profile.username,
                        style = MaterialTheme.typography.headlineSmall,
                        color = HolocallColors.TextPrimary,
                    )

                    Spacer(modifier = Modifier.height(4.dp))

                    // Username
                    Text(
                        text = "@${profile.username}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = HolocallColors.TextSecondary,
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Bio
                    if (profile.bio != null) {
                        Text(
                            text = profile.bio,
                            style = MaterialTheme.typography.bodyMedium,
                            color = HolocallColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 32.dp),
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    // 3D Avatar card (per design ref) → real avatar preview
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        onClick = onOpenAvatar,
                        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.ViewInAr, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("3D Avatar", style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary)
                                Text(
                                    when (profile.avatarStatus) {
                                        "COMPLETED" -> "Your 3D presence is ready"
                                        "PENDING", "UPLOADING", "PROCESSING", "RIGGING", "OPTIMIZING" -> "Your 3D avatar is being prepared"
                                        "FAILED" -> "Create your 3D presence"
                                        else -> "Create your 3D presence"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = HolocallColors.TextSecondary,
                                )
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HolocallColors.TextSecondary)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Friends (REAL accepted count) → opens Contacts
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        onClick = onNavigateToContacts,
                        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Default.People, contentDescription = null, tint = HolocallColors.PrimaryBlue)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${profile.friendCount} Friends", style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary)
                                Text("Find new friends", style = MaterialTheme.typography.bodySmall, color = HolocallColors.TextSecondary)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HolocallColors.TextSecondary)
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    // Quick links (Messenger-style rows)
                    var showAbout by remember { mutableStateOf(false) }
                    ProfileLinkRow(Icons.Default.Notifications, "Notifications") { onNavigateToSettings() }
                    ProfileLinkRow(Icons.Default.Shield, "Privacy & Security") { onNavigateToSettings() }
                    ProfileLinkRow(Icons.Default.Info, "About HOLOCALL") { showAbout = true }
                    ProfileLinkRow(Icons.Default.HelpOutline, "Help & Support") { onNavigateToSettings() }
                    if (showAbout) {
                        androidx.compose.material3.AlertDialog(
                            onDismissRequest = { showAbout = false },
                            containerColor = HolocallColors.SurfaceCard,
                            titleContentColor = HolocallColors.TextPrimary,
                            textContentColor = HolocallColors.TextPrimary,
                            confirmButton = { androidx.compose.material3.TextButton(onClick = { showAbout = false }) { Text("OK") } },
                            title = { Text("HOLOCALL") },
                            text = {
                            val v = runCatching {
                                context.packageManager.getPackageInfo(context.packageName, 0).versionName
                            }.getOrNull() ?: ""
                            Text("HOLOCALL — 3D Calls • Real Presence\nVersion $v\n\nMore than a call... A real hologram connection.")
                        },
                        )
                    }

                    Spacer(modifier = Modifier.height(24.dp))

                    // Actions
                    OutlinedButton(
                        onClick = {
                            bioInput = (profileState as? ProfileState.Success)?.data?.bio ?: ""
                            showEditDialog = true
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        Text("Edit Profile")
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Gradient logout (per design ref)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(48.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(24.dp))
                            .background(
                                androidx.compose.ui.graphics.Brush.linearGradient(
                                    listOf(HolocallColors.PrimaryBlue, HolocallColors.PrimaryPurple),
                                ),
                            )
                            .clickable { onLogout() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Logout, null, tint = HolocallColors.TextPrimary, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Logout", color = HolocallColors.TextPrimary, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                    }

                    Spacer(modifier = Modifier.height(32.dp))
                }

                is ProfileState.Error -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            (profileState as ProfileState.Error).message,
                            color = HolocallColors.Error,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(onClick = { viewModel?.loadProfile() }) { Text("Retry") }
                    }
                }

                else -> {}
            }
        }

        // Facebook-style Edit Profile: display name (read-only username shown), bio + photo
        if (showEditDialog) {
            AlertDialog(
                onDismissRequest = { showEditDialog = false },
                containerColor = HolocallColors.SurfaceCard,
                titleContentColor = HolocallColors.TextPrimary,
                textContentColor = HolocallColors.TextPrimary,
                title = { Text("Edit Profile") },
                text = {
                    Column {
                        if (pickedImageUri != null) {
                            Text("New photo selected ✓", color = HolocallColors.Success, fontSize = 13.sp)
                            Spacer(modifier = Modifier.height(8.dp))
                        }
                        OutlinedButton(
                            onClick = { photoPicker.launch("image/*") },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Choose profile photo")
                        }
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = bioInput,
                            onValueChange = { bioInput = it },
                            label = { Text("Bio") },
                            placeholder = { Text("Tell people about yourself…") },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier.fillMaxWidth(),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = HolocallColors.TextPrimary,
                                unfocusedTextColor = HolocallColors.TextPrimary,
                                focusedContainerColor = HolocallColors.SecondaryBackground,
                                unfocusedContainerColor = HolocallColors.SecondaryBackground,
                                focusedBorderColor = HolocallColors.PrimaryBlue,
                                unfocusedBorderColor = HolocallColors.Divider,
                                focusedLabelColor = HolocallColors.PrimaryBlue,
                                unfocusedLabelColor = HolocallColors.TextSecondary,
                                focusedPlaceholderColor = HolocallColors.TextSecondary,
                                unfocusedPlaceholderColor = HolocallColors.TextSecondary,
                                cursorColor = HolocallColors.PrimaryBlue,
                            ),
                        )
                        if (editState.error != null) {
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(editState.error ?: "", color = HolocallColors.Error, fontSize = 12.sp)
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            viewModel?.saveProfile(
                                bio = bioInput,
                                imageUri = pickedImageUri,
                            )
                        },
                        enabled = !editState.working,
                    ) {
                        if (editState.working) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = HolocallColors.TextPrimary,
                            )
                        } else {
                            Text("Save")
                        }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showEditDialog = false }) { Text("Cancel") }
                },
            )
        }
    }
}

@Composable
private fun ProfileLinkRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit = {},
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        onClick = onClick,
        colors = CardDefaults.cardColors(containerColor = HolocallColors.SurfaceCard),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = HolocallColors.PrimaryBlue)
            Spacer(modifier = Modifier.width(12.dp))
            Text(title, style = MaterialTheme.typography.bodyLarge, color = HolocallColors.TextPrimary, modifier = Modifier.weight(1f))
            Icon(Icons.Default.ChevronRight, contentDescription = null, tint = HolocallColors.TextSecondary)
        }
    }
}
